package com.zaswix.shield.service

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.zaswix.shield.data.firewall.BlockNetworkMode
import com.zaswix.shield.data.firewall.FirewallPreferences
import com.zaswix.shield.data.firewall.FirewallStateStore
import com.zaswix.shield.data.firewall.currentLocalDayKey
import com.zaswix.shield.data.firewall.millisUntilNextLocalMidnight
import com.zaswix.shield.data.network.NetworkUsageTracker
import com.zaswix.shield.data.stats.ByteFormatters
import com.zaswix.shield.data.stats.NetworkStatsRepository
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ActiveTransport {
    NONE,
    WIFI,
    MOBILE,
    OTHER,
}

/**
 * Rootless local sinkhole firewall built on Android's [VpnService].
 *
 * Selective Routing Optimization:
 * Calls [VpnService.Builder.addAllowedApplication] ONLY for currently blocked packages.
 * All unblocked applications bypass the TUN interface completely at the kernel routing
 * layer, resulting in zero speed throttling and negligible CPU/RAM overhead.
 */
class LocalFirewallVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var stateStore: FirewallStateStore

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val physicalNetworks = ConcurrentHashMap<Network, NetworkCapabilities>()

    private var tunInterface: ParcelFileDescriptor? = null
    private var sinkholeJob: Job? = null
    private var ruleObserverJob: Job? = null
    private var midnightResetJob: Job? = null
    private var quotaWatchJob: Job? = null

    @Volatile
    private var isStopping = false
    private var lastRoutedPackages: Set<String>? = null
    private var lastEffectiveCount: Int = -1

    // Number of quota-block apps waiting for the daily limit (VPN idle but "armed").
    // Used only for honest notification text; 0 whenever real blocking is active.
    private var armedAppCount: Int = 0
    private var lastArmedCount: Int = -1
    private var showConflictNoticeInNotif = false

    override fun onCreate() {
        super.onCreate()
        stateStore = FirewallStateStore(applicationContext)
        connectivityManager = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        FirewallNotificationHelper.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopFirewall(updateStore = true)
                return START_NOT_STICKY
            }

            null -> {
                // Android restarted us after the process was killed (common on MIUI).
                // Resume ONLY if the user left the firewall switched on; otherwise stay dead,
                // so no orphan "Firewall Idle" notification can reappear after turning it off.
                isStopping = false
                serviceScope.launch {
                    val enabled = runCatching { stateStore.state.first().firewallEnabled }
                        .getOrDefault(false)
                    if (!enabled || !safeStartForeground()) {
                        stopFirewall(updateStore = false)
                        return@launch
                    }
                    ensureNetworkCallbackRegistered()
                    ensureRuleObserverStarted()
                }
                return START_STICKY
            }

            ACTION_START, ACTION_RELOAD_RULES -> {
                isStopping = false
                if (!safeStartForeground()) {
                    stopFirewall(updateStore = true)
                    return START_NOT_STICKY
                }
                ensureNetworkCallbackRegistered()
                ensureRuleObserverStarted()
                return START_STICKY
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        // Invoked by Android if the user revokes VPN consent or starts another VPN app.
        stopFirewall(updateStore = true)
        super.onRevoke()
    }

    override fun onDestroy() {
        stopFirewall(updateStore = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureNetworkCallbackRegistered() {
        val cm = connectivityManager ?: return
        if (networkCallback != null) return

        // Seed ALL physical (non-VPN) internet networks before callback events arrive so a
        // captive/offline Wi-Fi doesn't hide active mobile data during startup (preventing leaks).
        @Suppress("DEPRECATION")
        runCatching { cm.allNetworks }.getOrDefault(emptyArray()).forEach { net ->
            runCatching { cm.getNetworkCapabilities(net) }.getOrNull()?.let { caps ->
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                ) {
                    physicalNetworks[net] = caps
                }
            }
        }
        _activeTransport.value = resolveActiveTransport()

        // Track underlying non-VPN internet networks so Mobile-only / Wi-Fi-only remains accurate
        // even while this local VPN TUN is active.
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cm.getNetworkCapabilities(network)?.let { caps ->
                    if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                        physicalNetworks[network] = caps
                        _activeTransport.value = resolveActiveTransport()
                        serviceScope.launch { runCatching { NetworkUsageTracker.checkpoint(applicationContext) } }
                    }
                }
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                    physicalNetworks[network] = networkCapabilities
                    _activeTransport.value = resolveActiveTransport()
                    serviceScope.launch { runCatching { NetworkUsageTracker.checkpoint(applicationContext) } }
                }
            }

            override fun onLost(network: Network) {
                physicalNetworks.remove(network)
                _activeTransport.value = resolveActiveTransport()
                serviceScope.launch { runCatching { NetworkUsageTracker.checkpoint(applicationContext) } }
            }

            override fun onUnavailable() {
                physicalNetworks.clear()
                _activeTransport.value = ActiveTransport.NONE
                serviceScope.launch { runCatching { NetworkUsageTracker.checkpoint(applicationContext) } }
            }
        }

        runCatching {
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        }
    }

    private fun unregisterNetworkCallback() {
        val cm = connectivityManager ?: return
        val cb = networkCallback ?: return
        runCatching { cm.unregisterNetworkCallback(cb) }
        networkCallback = null
        physicalNetworks.clear()
        _activeTransport.value = ActiveTransport.NONE
    }

    private fun resolveActiveTransport(): ActiveTransport {
        // Respect Android's active default network if it is a non-VPN validated physical network.
        val activeCaps = connectivityManager?.activeNetwork
            ?.let { runCatching { connectivityManager?.getNetworkCapabilities(it) }.getOrNull() }
            ?.takeIf {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
        if (activeCaps != null) {
            return when {
                activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ActiveTransport.WIFI
                activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ActiveTransport.MOBILE
                else -> ActiveTransport.OTHER
            }
        }

        val all = physicalNetworks.values
        val capsList = all
            .filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
            .ifEmpty { all.toList() }
        return when {
            capsList.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } -> ActiveTransport.WIFI
            capsList.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) } -> ActiveTransport.MOBILE
            capsList.isNotEmpty() -> ActiveTransport.OTHER
            else -> ActiveTransport.NONE
        }
    }

    private fun ensureRuleObserverStarted() {
        if (ruleObserverJob?.isActive == true) return
        ruleObserverJob = serviceScope.launch {
            combine(
                stateStore.state,
                _activeTransport,
            ) { prefs, transport -> prefs to transport }
                .distinctUntilChanged()
                .collect { (prefs, transport) ->
                    if (isStopping) return@collect

                    val todayKey = currentLocalDayKey()
                    if (prefs.quotaBreachActive && prefs.quotaBreachDayKey != todayKey) {
                        // Breach carried over past local midnight: clear it before applying rules.
                        stateStore.clearStaleQuotaBreach(todayKey)
                    }

                    syncMidnightResetTimer(prefs)

                    val effectiveBlocked = prefs.effectiveBlockedPackages(
                        ownPackageName = packageName,
                        todayKey = todayKey,
                    )
                    // Nothing to block and no quota auto-block armed: an idle VPN would only hog
                    // Android's single VPN slot and leave a pointless notification. Shut down fully.
                    val quotaArmed = prefs.autoBlockOnQuotaBreach && prefs.quotaBlockPackages.isNotEmpty()

                    // Armed = waiting for the daily limit; keep notification text truthful.
                    armedAppCount = if (effectiveBlocked.isEmpty() && quotaArmed) {
                        prefs.quotaBlockPackages.size
                    } else {
                        0
                    }
                    // In-service quota watcher: fast, adaptive polling while the (foreground)
                    // service is alive, instead of waiting for the 15-minute WorkManager tick.
                    syncQuotaWatcher(
                        shouldWatch = quotaArmed && !prefs.isQuotaBreachCurrentlyActive(todayKey),
                    )

                    if (effectiveBlocked.isEmpty() && !quotaArmed) {
                        _vpnError.value = "Firewall turned off: no apps are selected to block."
                        stopFirewall(updateStore = true)
                        return@collect
                    }

                    val routedPackages = computeRoutedPackages(
                        effectiveBlocked = effectiveBlocked,
                        mode = prefs.blockNetworkMode,
                        transport = transport,
                    )
                    val shouldShowConflictNotif = !prefs.vpnConflictNotifShown
                    showConflictNoticeInNotif = shouldShowConflictNotif

                    // Skip redundant TUN rebuilds when only unrelated preferences changed.
                    if (
                        tunInterface != null &&
                        lastRoutedPackages == routedPackages &&
                        lastEffectiveCount == effectiveBlocked.size &&
                        lastArmedCount == armedAppCount
                    ) {
                        return@collect
                    }

                    val rebuilt = rebuildTunnel(
                        routedPackages = routedPackages,
                        effectiveBlockedCount = effectiveBlocked.size,
                        showConflictNotice = shouldShowConflictNotif,
                    )
                    if (rebuilt && shouldShowConflictNotif) {
                        stateStore.markVpnConflictNotifShown()
                        showConflictNoticeInNotif = false
                    }
                }
        }
    }

    private fun syncMidnightResetTimer(prefs: FirewallPreferences) {
        if (!prefs.isQuotaBreachCurrentlyActive()) {
            midnightResetJob?.cancel()
            midnightResetJob = null
            return
        }
        if (midnightResetJob?.isActive == true) return

        // Automatically checkpoint 4G/5G sessions and expire quota-breach blocking at the next
        // local midnight even if the 15-minute WorkManager job has not yet run.
        midnightResetJob = serviceScope.launch {
            delay(millisUntilNextLocalMidnight())
            runCatching { NetworkUsageTracker.checkpoint(applicationContext) }
            stateStore.clearStaleQuotaBreach(currentLocalDayKey())
        }
    }

    /**
     * Polls today's mobile usage while quota auto-block is armed and no breach is active yet.
     * Poll rate adapts to how close the user is to the limit (cheap when far, tight when near),
     * so the overshoot is seconds instead of up to 15 minutes. On breach it flips
     * quotaBreachActive; [ensureRuleObserverStarted] then rebuilds the TUN with the quota apps.
     */
    private fun syncQuotaWatcher(shouldWatch: Boolean) {
        if (!shouldWatch) {
            quotaWatchJob?.cancel()
            quotaWatchJob = null
            return
        }
        if (quotaWatchJob?.isActive == true) return

        quotaWatchJob = serviceScope.launch {
            val repo = NetworkStatsRepository(applicationContext)
            while (isActive) {
                var nextDelayMs = QUOTA_WATCH_FAR_MS
                try {
                    runCatching { NetworkUsageTracker.checkpoint(applicationContext) }
                    if (repo.hasUsageStatsPermission()) {
                        val prefs = stateStore.state.first()
                        val quotaBytes = prefs.dailyQuotaBytes
                        val osTodayBytes = repo.queryTodayMobileBytes()
                        val (startMs, endMs) = com.zaswix.shield.data.stats.UsageInterval.TODAY.timeRangeMillis()
                        val liveTrackedMobile = runCatching {
                            NetworkUsageTracker.usageByLabel(applicationContext, startMs, endMs)
                                .filter { it.kind == com.zaswix.shield.data.network.NetKind.MOBILE }
                                .sumOf { it.totalBytes }
                        }.getOrDefault(0L)
                        val usedBytes = maxOf(osTodayBytes, liveTrackedMobile)

                        if (usedBytes >= quotaBytes) {
                            val today = currentLocalDayKey()
                            if (!prefs.isQuotaBreachCurrentlyActive(today)) {
                                stateStore.setQuotaBreachActive(active = true, dayKey = today)
                            }
                            if (prefs.lastQuotaAlertDayKey != today) {
                                FirewallNotificationHelper.showQuotaBreachedNotification(
                                    context = applicationContext,
                                    usedFormatted = ByteFormatters.formatBytes(usedBytes),
                                    limitFormatted = ByteFormatters.formatMb(prefs.dailyQuotaMb),
                                    mode = QuotaAlertMode.AUTO_ACTIVE,
                                )
                                stateStore.markQuotaAlertSent(today)
                            }
                            return@launch // Observer now enforces the block; no more polling needed.
                        }

                        val ratio = usedBytes.toDouble() / quotaBytes.toDouble()
                        nextDelayMs = when {
                            ratio >= 0.90 -> QUOTA_WATCH_NEAR_MS
                            ratio >= 0.70 -> QUOTA_WATCH_MID_MS
                            else -> QUOTA_WATCH_FAR_MS
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Never let a stats hiccup kill the service scope; retry on the next tick.
                }
                delay(nextDelayMs)
            }
        }
    }

    private fun computeRoutedPackages(
        effectiveBlocked: Set<String>,
        mode: BlockNetworkMode,
        transport: ActiveTransport,
    ): Set<String> {
        if (effectiveBlocked.isEmpty()) return emptySet()
        return when (mode) {
            BlockNetworkMode.BOTH -> effectiveBlocked
            BlockNetworkMode.MOBILE_ONLY -> {
                if (transport == ActiveTransport.MOBILE) effectiveBlocked else emptySet()
            }
            BlockNetworkMode.WIFI_ONLY -> {
                if (transport == ActiveTransport.WIFI) effectiveBlocked else emptySet()
            }
        }
    }

    /**
     * Reconstructs the local TUN interface leak-free:
     * builds and establishes the NEW TUN descriptor first, starts draining it, and only
     * then cancels the old sinkhole job and closes the OLD ParcelFileDescriptor.
     * If establish() fails while an old TUN exists, keeps the old TUN active and surfaces an error.
     */
    @Synchronized
    private fun rebuildTunnel(
        routedPackages: Set<String>,
        effectiveBlockedCount: Int,
        showConflictNotice: Boolean,
    ): Boolean {
        if (isStopping) return false

        val builder = Builder()
            .setSession(VPN_SESSION_NAME)
            .setMtu(TUN_MTU)
            .addAddress(TUN_IPV4_ADDRESS, 32)
            .addRoute("0.0.0.0", 0)
            .addAddress(TUN_IPV6_ADDRESS, 128)
            .addRoute("::", 0)
            .setBlocking(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Mark TUN as non-metered so Android does not restrict foreground connectivity hints.
            builder.setMetered(false)
        }

        // Selective routing: ONLY currently enforced blocked apps are added to the VPN allow-list.
        var addedRoutedCount = 0
        for (pkg in routedPackages) {
            if (pkg == packageName) continue
            try {
                builder.addAllowedApplication(pkg)
                addedRoutedCount++
            } catch (_: PackageManager.NameNotFoundException) {
                // Skip uninstalled packages cleanly.
            }
        }

        // CRITICAL SAFETY GUARD:
        // In Android VpnService, calling establish() with ZERO addAllowedApplication() entries
        // routes ALL device traffic into the VPN. When 0 apps are actively routed (idle or
        // paused for Wi-Fi/Mobile mode), route only our own package so other apps stay unaffected.
        if (addedRoutedCount == 0) {
            runCatching { builder.addAllowedApplication(packageName) }
        }

        val newTun = runCatching { builder.establish() }.getOrNull()
        if (newTun == null) {
            if (tunInterface != null) {
                // Preserve existing TUN so there is no protection leak; surface error state to UI.
                _vpnError.value = "Failed to reload VPN rules; keeping previous firewall tunnel active."
            } else {
                _vpnError.value = "Failed to establish local VPN tunnel. Verify VPN permission."
                stopFirewall(updateStore = true)
            }
            return false
        }

        val oldSinkholeJob = sinkholeJob
        val oldTun = tunInterface

        tunInterface = newTun
        lastRoutedPackages = routedPackages
        lastEffectiveCount = effectiveBlockedCount
        lastArmedCount = armedAppCount
        _vpnError.value = null
        _isRunning.value = true
        _activeBlockedCount.value = effectiveBlockedCount

        // Start draining the new TUN before tearing down the old one so packets never leak.
        sinkholeJob = startSinkholeDrainLoop(newTun, effectiveBlockedCount)

        oldSinkholeJob?.cancel()
        if (oldTun != null && oldTun !== newTun) {
            runCatching { oldTun.close() }
        }

        updateForegroundNotification(
            blockedCount = effectiveBlockedCount,
            droppedPackets = _droppedPacketCount.value,
            showConflictNotice = showConflictNotice,
        )

        // Persist enabled state ONLY after the service confirms isRunning == true.
        persistFirewallEnabled(enabled = true)
        return true
    }

    /**
     * Reads packets routed from blocked apps into a single pre-allocated 32 KB ByteBuffer
     * and drops them silently without writing any response back to the TUN interface.
     */
    private fun startSinkholeDrainLoop(
        tun: ParcelFileDescriptor,
        blockedCount: Int,
    ): Job = serviceScope.launch {
        val packetBuffer = ByteBuffer.allocate(PACKET_BUFFER_SIZE)
        var lastNotificationUpdateMs = SystemClock.elapsedRealtime()

        try {
            FileInputStream(tun.fileDescriptor).use { inputStream ->
                val channel = inputStream.channel
                while (isActive) {
                    packetBuffer.clear()
                    val bytesRead = channel.read(packetBuffer)
                    if (bytesRead > 0) {
                        val updatedCount = _droppedPacketCount.updateAndGet { it + 1L }

                        val now = SystemClock.elapsedRealtime()
                        if (now - lastNotificationUpdateMs >= NOTIFICATION_THROTTLE_MS) {
                            lastNotificationUpdateMs = now
                            updateForegroundNotification(
                                blockedCount = blockedCount,
                                droppedPackets = updatedCount,
                                showConflictNotice = false,
                            )
                        }
                    } else if (bytesRead < 0) {
                        break
                    }
                }
            }
        } catch (_: IOException) {
            // Expected when TUN file descriptor is closed during rule reload or shutdown.
        } catch (_: Exception) {
            // Guard against interrupted channel closes on service teardown.
        }
    }

    /** Enters foreground mode; returns false if Android refuses (restricted background start). */
    private fun safeStartForeground(): Boolean = try {
        startForegroundWithNotification(
            blockedCount = _activeBlockedCount.value,
            droppedPackets = _droppedPacketCount.value,
            showConflictNotice = showConflictNoticeInNotif,
        )
        true
    } catch (_: Exception) {
        _vpnError.value = "Unable to run firewall in the background. Open Zaswix Shield and try again."
        false
    }

    private fun startForegroundWithNotification(
        blockedCount: Int,
        droppedPackets: Long,
        showConflictNotice: Boolean,
    ) {
        val notification = FirewallNotificationHelper.buildFirewallNotification(
            context = this,
            blockedAppsCount = blockedCount,
            droppedPackets = droppedPackets,
            showVpnConflictNotice = showConflictNotice,
            armedAppsCount = armedAppCount,
        )
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            FirewallNotificationHelper.NOTIFICATION_ID_FIREWALL,
            notification,
            serviceType,
        )
    }

    private fun updateForegroundNotification(
        blockedCount: Int,
        droppedPackets: Long,
        showConflictNotice: Boolean,
    ) {
        // A late update after stopForeground(REMOVE) would re-post the ongoing notification
        // with no service attached to it - that is the "notification never goes away" bug.
        if (isStopping || !_isRunning.value) return
        if (!FirewallNotificationHelper.canPostNotifications(this)) return
        val notification = FirewallNotificationHelper.buildFirewallNotification(
            context = this,
            blockedAppsCount = blockedCount,
            droppedPackets = droppedPackets,
            showVpnConflictNotice = showConflictNotice,
            armedAppsCount = armedAppCount,
        )
        runCatching {
            NotificationManagerCompat.from(this).notify(
                FirewallNotificationHelper.NOTIFICATION_ID_FIREWALL,
                notification,
            )
        }
    }

    private fun persistFirewallEnabled(enabled: Boolean) {
        // Shared mutex + scope serialize DataStore writes across rapid service stop/restart cycles.
        persistScope.launch {
            storeWriteMutex.withLock {
                if (enabled && isStopping) return@withLock
                runCatching { stateStore.setFirewallEnabled(enabled) }
            }
        }
    }

    @Synchronized
    private fun stopFirewall(updateStore: Boolean) {
        isStopping = true
        midnightResetJob?.cancel()
        midnightResetJob = null
        quotaWatchJob?.cancel()
        quotaWatchJob = null
        ruleObserverJob?.cancel()
        ruleObserverJob = null
        sinkholeJob?.cancel()
        sinkholeJob = null
        unregisterNetworkCallback()
        closeTunQuietly()
        lastRoutedPackages = null
        lastEffectiveCount = -1
        lastArmedCount = -1
        armedAppCount = 0

        _isRunning.value = false
        _activeBlockedCount.value = 0
        // Reset packet counter whenever the firewall stops so stale session counts do not linger.
        resetDroppedCounter()

        if (updateStore) {
            persistFirewallEnabled(enabled = false)
        }

        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Belt and braces: also cancel by id, in case the service was never in foreground mode
        // (e.g. a STOP command arriving at a freshly created service).
        runCatching {
            NotificationManagerCompat.from(this)
                .cancel(FirewallNotificationHelper.NOTIFICATION_ID_FIREWALL)
        }
        stopSelf()
    }

    private fun closeTunQuietly() {
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    companion object {
        const val ACTION_START = "com.zaswix.shield.action.START_FIREWALL"
        const val ACTION_STOP = "com.zaswix.shield.action.STOP_FIREWALL"
        const val ACTION_RELOAD_RULES = "com.zaswix.shield.action.RELOAD_RULES"

        private const val VPN_SESSION_NAME = "Zaswix Shield Local Firewall"
        private const val TUN_IPV4_ADDRESS = "10.0.0.2"
        private const val TUN_IPV6_ADDRESS = "fd00:1:fd00:1:fd00:1:fd00:1"
        private const val TUN_MTU = 1500
        private const val PACKET_BUFFER_SIZE = 32_768
        private const val NOTIFICATION_THROTTLE_MS = 2_000L

        private val storeWriteMutex = Mutex()
        private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // Adaptive quota polling: far (<70% used), mid (70-90%), near (>=90%).
        private const val QUOTA_WATCH_FAR_MS = 5L * 60_000L
        private const val QUOTA_WATCH_MID_MS = 60_000L
        private const val QUOTA_WATCH_NEAR_MS = 20_000L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _droppedPacketCount = MutableStateFlow(0L)
        val droppedPacketCount: StateFlow<Long> = _droppedPacketCount.asStateFlow()

        private val _activeBlockedCount = MutableStateFlow(0)
        val activeBlockedCount: StateFlow<Int> = _activeBlockedCount.asStateFlow()

        private val _activeTransport = MutableStateFlow(ActiveTransport.NONE)
        val activeTransport: StateFlow<ActiveTransport> = _activeTransport.asStateFlow()

        private val _vpnError = MutableStateFlow<String?>(null)
        val vpnError: StateFlow<String?> = _vpnError.asStateFlow()

        fun resetDroppedCounter() {
            _droppedPacketCount.value = 0L
        }

        fun clearVpnError() {
            _vpnError.value = null
        }

        /**
         * Starts the foreground VPN service safely on Android 12+.
         * Returns false if foreground service start is disallowed from the current app state.
         */
        fun start(context: Context): Boolean {
            val intent = Intent(context, LocalFirewallVpnService::class.java).apply {
                action = ACTION_START
            }
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    _vpnError.value = "Cannot start firewall from background. Open Zaswix Shield to start."
                    false
                } else if (e is IllegalStateException || e is SecurityException) {
                    _vpnError.value = "Unable to start firewall service. Check VPN permission and battery settings."
                    false
                } else {
                    throw e
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocalFirewallVpnService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
