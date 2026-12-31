package com.zaswix.shield.ui

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zaswix.shield.R
import com.zaswix.shield.data.firewall.BlockNetworkMode
import com.zaswix.shield.data.firewall.FirewallPreferences
import com.zaswix.shield.data.firewall.FirewallStateStore
import com.zaswix.shield.data.firewall.currentLocalDayKey
import com.zaswix.shield.data.network.CellularGenerationMonitor
import com.zaswix.shield.data.network.NetUsageRow
import com.zaswix.shield.data.network.NetworkLabelResolver
import com.zaswix.shield.data.network.NetworkUsageTracker
import com.zaswix.shield.data.network.RebootTrafficTotals
import com.zaswix.shield.data.stats.AppIconCache
import com.zaswix.shield.data.stats.AppNetworkUsage
import com.zaswix.shield.data.stats.NetworkStatsRepository
import com.zaswix.shield.data.stats.TrafficBreakdown
import com.zaswix.shield.data.stats.UsageInterval
import com.zaswix.shield.service.ActiveTransport
import com.zaswix.shield.service.FirewallNotificationHelper
import com.zaswix.shield.service.LocalFirewallVpnService
import com.zaswix.shield.worker.QuotaCheckScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppFilterMode {
    ALL,
    ALLOWED,
    BLOCKED,
}

/**
 * Immutable UI state consumed by DashboardScreen, AppsControlScreen, and PermissionsOnboardingSheet.
 */
data class NetGuardUiState(
    val selectedInterval: UsageInterval = UsageInterval.TODAY,
    val selectedDayOffset: Int = 0,
    val totalMobile: TrafficBreakdown = TrafficBreakdown(),
    val totalWifi: TrafficBreakdown = TrafficBreakdown(),
    val todayMobileBytes: Long = 0L,
    val rebootTraffic: RebootTrafficTotals = RebootTrafficTotals(),
    val allApps: List<AppNetworkUsage> = emptyList(),
    val networkBreakdown: List<NetUsageRow> = emptyList(),
    val hasNetworkDetailPermission: Boolean = false,
    val selectedThemeId: String = FirewallPreferences.DEFAULT_THEME_ID,
    val appFilterMode: AppFilterMode = AppFilterMode.ALL,
    val totalVisibleAppsCount: Int = 0,
    val filteredApps: List<AppNetworkUsage> = emptyList(),
    val topConsumers: List<AppNetworkUsage> = emptyList(),
    val blockedPackages: Set<String> = emptySet(),
    val quotaBlockPackages: Set<String> = emptySet(),
    val effectiveBlockedPackages: Set<String> = emptySet(),
    val quotaBreachActive: Boolean = false,
    val blockNetworkMode: BlockNetworkMode = BlockNetworkMode.BOTH,
    val activeTransport: ActiveTransport = ActiveTransport.NONE,
    val isFirewallActive: Boolean = false,
    val droppedPacketCount: Long = 0L,
    val dailyQuotaMb: Long = FirewallPreferences.DEFAULT_DAILY_QUOTA_MB,
    val autoBlockOnQuotaBreach: Boolean = true,
    val showVpnConflictNotice: Boolean = false,
    val vpnErrorMessage: String? = null,
    val hasUsageAccess: Boolean = false,
    val hasVpnConsent: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val searchQuery: String = "",
    val showSystemApps: Boolean = false,
    val showBlockedOnly: Boolean = false,
    val sortByUsage: Boolean = true,
    val isLoading: Boolean = true,
) {
    val dailyQuotaBytes: Long
        get() = dailyQuotaMb.coerceAtLeast(1L) * FirewallPreferences.BYTES_PER_MEGABYTE

    val dailyQuotaProgress: Float
        get() = (todayMobileBytes.toDouble() / dailyQuotaBytes.toDouble())
            .toFloat()
            .coerceIn(0f, 1f)

    val isQuotaBreached: Boolean
        get() = todayMobileBytes >= dailyQuotaBytes

    val hasEffectiveBlockedApps: Boolean
        get() = effectiveBlockedPackages.isNotEmpty()

    val isBlockingCurrentTransport: Boolean
        get() = isFirewallActive && hasEffectiveBlockedApps && when (blockNetworkMode) {
            BlockNetworkMode.BOTH -> true
            BlockNetworkMode.MOBILE_ONLY -> activeTransport == ActiveTransport.MOBILE
            BlockNetworkMode.WIFI_ONLY -> activeTransport == ActiveTransport.WIFI
        }

    val maxAppUsageBytes: Long
        get() = allApps.maxOfOrNull { it.totalBytes } ?: 0L

    val missingRequiredPermission: Boolean
        get() = !hasUsageAccess || !hasVpnConsent
}

private data class StatsSlice(
    val selectedInterval: UsageInterval = UsageInterval.TODAY,
    val selectedDayOffset: Int = 0,
    val totalMobile: TrafficBreakdown = TrafficBreakdown(),
    val totalWifi: TrafficBreakdown = TrafficBreakdown(),
    val todayMobileBytes: Long = 0L,
    val rebootTraffic: RebootTrafficTotals = RebootTrafficTotals(),
    val allApps: List<AppNetworkUsage> = emptyList(),
    val networkBreakdown: List<NetUsageRow> = emptyList(),
    val isLoading: Boolean = true,
)

private data class FilterSlice(
    val searchQuery: String = "",
    val showSystemApps: Boolean = false,
    val appFilterMode: AppFilterMode = AppFilterMode.ALL,
    val sortByUsage: Boolean = true,
)

private data class PermissionSlice(
    val hasUsageAccess: Boolean = false,
    val hasVpnConsent: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val hasNetworkDetailPermission: Boolean = false,
)

private data class VpnRuntimeSlice(
    val isRunning: Boolean = false,
    val droppedPacketCount: Long = 0L,
    val activeTransport: ActiveTransport = ActiveTransport.NONE,
    val serviceError: String? = null,
    val localStartError: String? = null,
)

/**
 * Application-scoped ViewModel orchestrating NetworkStatsRepository, FirewallStateStore,
 * LocalFirewallVpnService reactive state, and WorkManager quota scheduling.
 */
class NetGuardViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val statsRepository = NetworkStatsRepository(appContext)
    private val firewallStateStore = FirewallStateStore(appContext)
    val iconCache = AppIconCache(appContext)

    private val statsSlice = MutableStateFlow(StatsSlice())
    private val filterSlice = MutableStateFlow(FilterSlice())
    private val permissionSlice = MutableStateFlow(PermissionSlice())
    private val localStartError = MutableStateFlow<String?>(null)

    private val vpnRuntimeFlow = combine(
        LocalFirewallVpnService.isRunning,
        LocalFirewallVpnService.droppedPacketCount,
        LocalFirewallVpnService.activeTransport,
        LocalFirewallVpnService.vpnError,
        localStartError,
    ) { running, dropped, transport, serviceError, startError ->
        VpnRuntimeSlice(
            isRunning = running,
            droppedPacketCount = dropped,
            activeTransport = transport,
            serviceError = serviceError,
            localStartError = startError,
        )
    }

    val uiState: StateFlow<NetGuardUiState> = combine(
        statsSlice,
        filterSlice,
        permissionSlice,
        firewallStateStore.state,
        vpnRuntimeFlow,
    ) { stats, filter, perms, prefs, vpnRuntime ->
        val query = filter.searchQuery.trim()
        val todayKey = currentLocalDayKey()
        val breachActive = prefs.isQuotaBreachCurrentlyActive(todayKey)
        val effectiveBlocked = prefs.effectiveBlockedPackages(
            ownPackageName = appContext.packageName,
            todayKey = todayKey,
        )

        val baseVisibleApps = stats.allApps.asSequence()
            .filter { app -> filter.showSystemApps || !app.isSystemApp }
            .filter { app ->
                query.isEmpty() ||
                    app.appName.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
            }
            .toList()

        val visibleApps = baseVisibleApps.asSequence()
            .filter { app ->
                when (filter.appFilterMode) {
                    AppFilterMode.ALL -> true
                    AppFilterMode.ALLOWED -> app.packageName !in prefs.blockedPackages
                    AppFilterMode.BLOCKED -> app.packageName in prefs.blockedPackages
                }
            }
            .let { seq ->
                if (filter.sortByUsage) {
                    seq.sortedWith(
                        compareByDescending<AppNetworkUsage> { it.totalBytes }
                            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.appName },
                    )
                } else {
                    seq.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.appName })
                }
            }
            .toList()

        val topConsumers = stats.allApps
            .asSequence()
            .filter { it.totalBytes > 0L }
            .sortedWith(
                compareBy<AppNetworkUsage> { it.isSystemApp }
                    .thenByDescending { it.totalBytes },
            )
            .distinctBy { it.uid }
            .sortedByDescending { it.totalBytes }
            .take(5)
            .toList()

        NetGuardUiState(
            selectedInterval = stats.selectedInterval,
            selectedDayOffset = stats.selectedDayOffset,
            totalMobile = stats.totalMobile,
            totalWifi = stats.totalWifi,
            todayMobileBytes = stats.todayMobileBytes,
            rebootTraffic = stats.rebootTraffic,
            allApps = stats.allApps,
            networkBreakdown = stats.networkBreakdown,
            hasNetworkDetailPermission = perms.hasNetworkDetailPermission,
            selectedThemeId = prefs.selectedThemeId,
            appFilterMode = filter.appFilterMode,
            totalVisibleAppsCount = baseVisibleApps.size,
            filteredApps = visibleApps,
            topConsumers = topConsumers,
            blockedPackages = prefs.blockedPackages,
            quotaBlockPackages = prefs.quotaBlockPackages,
            effectiveBlockedPackages = effectiveBlocked,
            quotaBreachActive = breachActive,
            blockNetworkMode = prefs.blockNetworkMode,
            activeTransport = vpnRuntime.activeTransport,
            isFirewallActive = vpnRuntime.isRunning,
            droppedPacketCount = vpnRuntime.droppedPacketCount,
            dailyQuotaMb = prefs.dailyQuotaMb,
            autoBlockOnQuotaBreach = prefs.autoBlockOnQuotaBreach,
            showVpnConflictNotice = !prefs.vpnConflictNoticeDismissed,
            vpnErrorMessage = vpnRuntime.serviceError ?: vpnRuntime.localStartError,
            hasUsageAccess = perms.hasUsageAccess,
            hasVpnConsent = perms.hasVpnConsent,
            hasNotificationPermission = perms.hasNotificationPermission,
            searchQuery = filter.searchQuery,
            showSystemApps = filter.showSystemApps,
            showBlockedOnly = filter.appFilterMode == AppFilterMode.BLOCKED,
            sortByUsage = filter.sortByUsage,
            isLoading = stats.isLoading,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = NetGuardUiState(),
    )

    init {
        FirewallNotificationHelper.ensureChannels(appContext)
        QuotaCheckScheduler.schedulePeriodicCheck(appContext)
        viewModelScope.launch {
            firewallStateStore.clearStaleQuotaBreach(currentLocalDayKey())
        }
        refreshPermissions()
        refreshStats()
    }

    fun refreshPermissions() {
        // The user may have just granted READ_PHONE_STATE: start 4G/5G listening right away.
        CellularGenerationMonitor.ensureRegistered(appContext)
        val usageGranted = statsRepository.hasUsageStatsPermission()
        val vpnConsented = runCatching { VpnService.prepare(appContext) == null }.getOrDefault(false)
        val notifGranted = FirewallNotificationHelper.canPostNotifications(appContext)
        permissionSlice.value = PermissionSlice(
            hasUsageAccess = usageGranted,
            hasVpnConsent = vpnConsented,
            hasNotificationPermission = notifGranted,
            hasNetworkDetailPermission = NetworkLabelResolver.hasDetailPermissions(appContext),
        )
    }

    private var refreshStatsJob: kotlinx.coroutines.Job? = null

    fun refreshStats(
        interval: UsageInterval = statsSlice.value.selectedInterval,
        dayOffset: Int = statsSlice.value.selectedDayOffset,
    ) {
        val safeDayOffset = if (interval == UsageInterval.TODAY) {
            dayOffset.coerceIn(0, UsageInterval.MAX_DAY_OFFSET)
        } else {
            0
        }
        refreshStatsJob?.cancel()
        refreshStatsJob = viewModelScope.launch {
            firewallStateStore.clearStaleQuotaBreach(currentLocalDayKey())
            statsSlice.value = statsSlice.value.copy(
                selectedInterval = interval,
                selectedDayOffset = safeDayOffset,
                isLoading = true,
            )
            refreshPermissions()
            val snapshot = statsRepository.fetchUsageSnapshot(interval, dayOffset = safeDayOffset)
            val todayMobile = if (interval == UsageInterval.TODAY && safeDayOffset == 0) {
                snapshot.totalMobile.totalBytes
            } else {
                statsRepository.queryTodayMobileBytes()
            }
            // Per-network (Wi-Fi name / 4G / 5G) split and since-reboot hardware counters.
            val (fromMs, toMs) = interval.timeRangeMillis(dayOffset = safeDayOffset)
            val (networkBreakdown, rebootTraffic) = withContext(Dispatchers.IO) {
                runCatching {
                    NetworkUsageTracker.onNetworkMaybeChanged(appContext)
                    val rawBreakdown = NetworkUsageTracker.usageByLabel(appContext, fromMs, toMs)
                    val unattributedLabel = appContext.getString(R.string.net_breakdown_mobile_before_monitor)
                    val breakdown = NetworkUsageTracker.reconcileWithOsTotals(
                        rows = rawBreakdown,
                        osMobileBytes = snapshot.totalMobile.totalBytes,
                        osWifiBytes = snapshot.totalWifi.totalBytes,
                        hasUsageAccess = snapshot.hasUsageAccess,
                        unattributedMobileLabel = unattributedLabel,
                    )
                    val reboot = NetworkUsageTracker.readSinceRebootTotals()
                    breakdown to reboot
                }.getOrDefault(emptyList<NetUsageRow>() to RebootTrafficTotals())
            }
            statsSlice.value = StatsSlice(
                selectedInterval = interval,
                selectedDayOffset = safeDayOffset,
                totalMobile = snapshot.totalMobile,
                totalWifi = snapshot.totalWifi,
                todayMobileBytes = todayMobile,
                rebootTraffic = rebootTraffic,
                allApps = snapshot.apps,
                networkBreakdown = networkBreakdown,
                isLoading = false,
            )
            permissionSlice.value = permissionSlice.value.copy(
                hasUsageAccess = snapshot.hasUsageAccess,
            )
        }
    }

    fun selectInterval(interval: UsageInterval) {
        val targetOffset = if (interval == UsageInterval.TODAY) statsSlice.value.selectedDayOffset else 0
        if (interval == statsSlice.value.selectedInterval &&
            targetOffset == statsSlice.value.selectedDayOffset &&
            !statsSlice.value.isLoading
        ) return
        refreshStats(interval, targetOffset)
    }

    fun selectDayOffset(dayOffset: Int) {
        val clamped = dayOffset.coerceIn(0, UsageInterval.MAX_DAY_OFFSET)
        if (statsSlice.value.selectedInterval == UsageInterval.TODAY &&
            clamped == statsSlice.value.selectedDayOffset &&
            !statsSlice.value.isLoading
        ) return
        refreshStats(UsageInterval.TODAY, clamped)
    }

    fun setSelectedThemeId(themeId: String) {
        viewModelScope.launch {
            firewallStateStore.setSelectedThemeId(themeId)
        }
    }

    fun togglePackageBlocked(packageName: String) {
        viewModelScope.launch {
            firewallStateStore.togglePackageBlocked(packageName)
        }
    }

    fun toggleQuotaBlockPackage(packageName: String) {
        viewModelScope.launch {
            firewallStateStore.toggleQuotaBlockPackage(packageName)
        }
    }

    fun clearAllBlockedPackages() {
        viewModelScope.launch {
            firewallStateStore.clearBlockedPackages()
        }
    }

    fun setDailyQuotaMb(quotaMb: Long) {
        viewModelScope.launch {
            firewallStateStore.setDailyQuotaMb(quotaMb)
        }
    }

    fun setAutoBlockOnQuotaBreach(enabled: Boolean) {
        viewModelScope.launch {
            firewallStateStore.setAutoBlockOnQuotaBreach(enabled)
        }
    }

    fun setBlockNetworkMode(mode: BlockNetworkMode) {
        viewModelScope.launch {
            firewallStateStore.setBlockNetworkMode(mode)
        }
    }

    fun dismissVpnConflictNotice() {
        viewModelScope.launch {
            firewallStateStore.dismissVpnConflictNotice()
        }
    }

    fun dismissVpnError() {
        localStartError.value = null
        LocalFirewallVpnService.clearVpnError()
    }

    /**
     * Requests a VPN state change. Returns a system consent [Intent] if user approval is
     * required before starting [LocalFirewallVpnService], or null if handled immediately.
     */
    fun requestFirewallToggle(enable: Boolean): Intent? {
        if (!enable) {
            viewModelScope.launch { firewallStateStore.setFirewallEnabled(false) }
            LocalFirewallVpnService.stop(appContext)
            return null
        }

        val consentIntent = runCatching { VpnService.prepare(appContext) }.getOrNull()
        if (consentIntent != null) {
            return consentIntent
        }

        startFirewallAfterConsent()
        return null
    }

    fun startFirewallAfterConsent() {
        refreshPermissions()
        localStartError.value = null
        LocalFirewallVpnService.clearVpnError()
        // Do not persist firewallEnabled = true until LocalFirewallVpnService confirms isRunning == true.
        val started = LocalFirewallVpnService.start(appContext)
        if (!started) {
            localStartError.value = "Unable to start Zaswix Shield firewall service."
            viewModelScope.launch {
                firewallStateStore.setFirewallEnabled(false)
            }
        }
    }

    fun prepareVpnConsentIntent(): Intent? =
        runCatching { VpnService.prepare(appContext) }.getOrNull()

    fun updateSearchQuery(query: String) {
        filterSlice.value = filterSlice.value.copy(searchQuery = query)
    }

    fun toggleShowSystemApps() {
        filterSlice.value = filterSlice.value.copy(
            showSystemApps = !filterSlice.value.showSystemApps,
        )
    }

    fun setAppFilterMode(mode: AppFilterMode) {
        filterSlice.value = filterSlice.value.copy(appFilterMode = mode)
    }

    fun toggleShowBlockedOnly() {
        val next = if (filterSlice.value.appFilterMode == AppFilterMode.BLOCKED) {
            AppFilterMode.ALL
        } else {
            AppFilterMode.BLOCKED
        }
        filterSlice.value = filterSlice.value.copy(appFilterMode = next)
    }

    fun toggleSortByUsage() {
        filterSlice.value = filterSlice.value.copy(
            sortByUsage = !filterSlice.value.sortByUsage,
        )
    }

    override fun onCleared() {
        iconCache.clear()
        super.onCleared()
    }
}
