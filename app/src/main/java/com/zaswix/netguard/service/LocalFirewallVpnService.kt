package com.zaswix.netguard.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.zaswix.netguard.data.firewall.FirewallStateStore
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Rootless local sinkhole firewall built on Android's [VpnService].
 *
 * Selective Routing Optimization:
 * Calls [VpnService.Builder.addAllowedApplication] ONLY for user-blocked packages.
 * All unblocked applications bypass the TUN interface completely at the kernel routing
 * layer, resulting in zero speed throttling and negligible CPU/RAM overhead.
 *
 * Packets from blocked apps enter the local TUN descriptor (`10.0.0.2/32`, DNS `1.1.1.1`)
 * and are drained into a single reusable buffer and silently dropped.
 */
class LocalFirewallVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var stateStore: FirewallStateStore

    private var tunInterface: ParcelFileDescriptor? = null
    private var sinkholeJob: Job? = null
    private var ruleObserverJob: Job? = null
    private var currentBlockedPackages: Set<String> = emptySet()

    override fun onCreate() {
        super.onCreate()
        stateStore = FirewallStateStore(applicationContext)
        FirewallNotificationHelper.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopFirewall(updateStore = true)
                return START_NOT_STICKY
            }

            ACTION_START, ACTION_RELOAD_RULES, null -> {
                startForegroundWithNotification(
                    blockedCount = currentBlockedPackages.size,
                    droppedPackets = _droppedPacketCount.value,
                )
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

    private fun ensureRuleObserverStarted() {
        if (ruleObserverJob?.isActive == true) return
        ruleObserverJob = serviceScope.launch {
            stateStore.state
                .map { it.blockedPackages }
                .distinctUntilChanged()
                .collect { blockedPackages ->
                    currentBlockedPackages = blockedPackages
                    _activeBlockedCount.value = blockedPackages.size
                    rebuildTunnel(blockedPackages)
                }
        }
    }

    /**
     * Reconstructs the local TUN interface whenever the blocked package list changes.
     */
    @Synchronized
    private fun rebuildTunnel(blockedPackages: Set<String>) {
        // Stop active packet reader before closing the previous TUN file descriptor.
        sinkholeJob?.cancel()
        sinkholeJob = null
        closeTunQuietly()

        val builder = Builder()
            .setSession(VPN_SESSION_NAME)
            .setMtu(TUN_MTU)
            .addAddress(TUN_IPV4_ADDRESS, 32)
            .addRoute("0.0.0.0", 0)
            .addAddress(TUN_IPV6_ADDRESS, 128)
            .addRoute("::", 0)
            .addDnsServer(TUN_DNS_SERVER)
            .setBlocking(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Mark TUN as non-metered so Android does not restrict foreground connectivity hints.
            builder.setMetered(false)
        }

        // Selective routing: ONLY blocked apps are added to the VPN allow-list.
        var addedBlockedCount = 0
        for (pkg in blockedPackages) {
            if (pkg == packageName) continue
            try {
                builder.addAllowedApplication(pkg)
                addedBlockedCount++
            } catch (_: PackageManager.NameNotFoundException) {
                // Skip uninstalled packages cleanly.
            }
        }

        // CRITICAL SAFETY GUARD:
        // In Android VpnService, calling establish() with ZERO addAllowedApplication() entries
        // routes ALL device traffic into the VPN. When the user has 0 blocked apps, route only
        // our own non-networked package so unblocked apps never lose internet connectivity.
        if (addedBlockedCount == 0) {
            runCatching { builder.addAllowedApplication(packageName) }
        }

        val established = runCatching { builder.establish() }.getOrNull()
        if (established == null) {
            // VPN permission was not granted or revoked externally.
            stopFirewall(updateStore = true)
            return
        }

        tunInterface = established
        _isRunning.value = true
        _activeBlockedCount.value = addedBlockedCount

        updateForegroundNotification(
            blockedCount = addedBlockedCount,
            droppedPackets = _droppedPacketCount.value,
        )

        startSinkholeDrainLoop(established, addedBlockedCount)
    }

    /**
     * Reads packets routed from blocked apps into a single pre-allocated 32 KB ByteBuffer
     * and drops them silently without writing any response back to the TUN interface.
     */
    private fun startSinkholeDrainLoop(
        tun: ParcelFileDescriptor,
        blockedCount: Int,
    ) {
        sinkholeJob = serviceScope.launch {
            val packetBuffer = ByteBuffer.allocate(PACKET_BUFFER_SIZE)
            var lastNotificationUpdateMs = SystemClock.elapsedRealtime()

            try {
                FileInputStream(tun.fileDescriptor).use { inputStream ->
                    val channel = inputStream.channel
                    while (isActive) {
                        packetBuffer.clear()
                        val bytesRead = channel.read(packetBuffer)
                        if (bytesRead > 0) {
                            // Packet silently discarded; increment live blocked counter.
                            val updatedCount = _droppedPacketCount.value + 1L
                            _droppedPacketCount.value = updatedCount

                            val now = SystemClock.elapsedRealtime()
                            if (now - lastNotificationUpdateMs >= NOTIFICATION_THROTTLE_MS) {
                                lastNotificationUpdateMs = now
                                updateForegroundNotification(
                                    blockedCount = blockedCount,
                                    droppedPackets = updatedCount,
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
    }

    private fun startForegroundWithNotification(
        blockedCount: Int,
        droppedPackets: Long,
    ) {
        val notification = FirewallNotificationHelper.buildFirewallNotification(
            context = this,
            blockedAppsCount = blockedCount,
            droppedPackets = droppedPackets,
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
    ) {
        if (!FirewallNotificationHelper.canPostNotifications(this)) return
        val notification = FirewallNotificationHelper.buildFirewallNotification(
            context = this,
            blockedAppsCount = blockedCount,
            droppedPackets = droppedPackets,
        )
        runCatching {
            NotificationManagerCompat.from(this).notify(
                FirewallNotificationHelper.NOTIFICATION_ID_FIREWALL,
                notification,
            )
        }
    }

    @Synchronized
    private fun stopFirewall(updateStore: Boolean) {
        ruleObserverJob?.cancel()
        ruleObserverJob = null
        sinkholeJob?.cancel()
        sinkholeJob = null
        closeTunQuietly()

        _isRunning.value = false
        _activeBlockedCount.value = 0

        if (updateStore) {
            // Persist disabled state asynchronously before stopping the service.
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { stateStore.setFirewallEnabled(false) }
            }
        }

        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun closeTunQuietly() {
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    companion object {
        const val ACTION_START = "com.zaswix.netguard.action.START_FIREWALL"
        const val ACTION_STOP = "com.zaswix.netguard.action.STOP_FIREWALL"
        const val ACTION_RELOAD_RULES = "com.zaswix.netguard.action.RELOAD_RULES"

        private const val VPN_SESSION_NAME = "NetGuard Local Firewall"
        private const val TUN_IPV4_ADDRESS = "10.0.0.2"
        private const val TUN_IPV6_ADDRESS = "fd00:1:fd00:1:fd00:1:fd00:1"
        private const val TUN_DNS_SERVER = "1.1.1.1"
        private const val TUN_MTU = 1500
        private const val PACKET_BUFFER_SIZE = 32_768
        private const val NOTIFICATION_THROTTLE_MS = 2_000L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _droppedPacketCount = MutableStateFlow(0L)
        val droppedPacketCount: StateFlow<Long> = _droppedPacketCount.asStateFlow()

        private val _activeBlockedCount = MutableStateFlow(0)
        val activeBlockedCount: StateFlow<Int> = _activeBlockedCount.asStateFlow()

        fun resetDroppedCounter() {
            _droppedPacketCount.value = 0L
        }

        fun start(context: Context) {
            val intent = Intent(context, LocalFirewallVpnService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocalFirewallVpnService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
