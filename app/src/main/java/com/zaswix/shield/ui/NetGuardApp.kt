package com.zaswix.shield.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zaswix.shield.R
import com.zaswix.shield.ui.components.ThemeStudioSheet
import com.zaswix.shield.ui.screens.AppsControlScreen
import com.zaswix.shield.ui.screens.DashboardScreen
import com.zaswix.shield.ui.screens.PermissionsOnboardingSheet
import com.zaswix.shield.ui.theme.NetGuardTheme
import com.zaswix.shield.ui.theme.ShieldTheme
import com.zaswix.shield.ui.theme.findShieldTheme

enum class LaunchNotificationAction {
    START_FIREWALL,
    OPEN_APPS_TAB,
}

private enum class NetGuardDestination {
    DASHBOARD,
    APPS_CONTROL,
}

/**
 * Root adaptive shell for Zaswix Shield supporting compact handhelds (NavigationBar)
 * and medium/expanded screens (NavigationRail) with edge-to-edge WindowInsets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetGuardApp(
    launchAction: LaunchNotificationAction? = null,
    onConsumeLaunchAction: () -> Unit = {},
    viewModel: NetGuardViewModel = viewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeThemePreset = findShieldTheme(uiState.selectedThemeId)

    LaunchedEffect(activeThemePreset.colors.isDark) {
        val activity = context as? ComponentActivity ?: return@LaunchedEffect
        val isDark = activeThemePreset.colors.isDark
        activity.enableEdgeToEdge(
            statusBarStyle = if (isDark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            },
            navigationBarStyle = if (isDark) {
                SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            },
        )
    }

    var currentDestination by rememberSaveable { mutableStateOf(NetGuardDestination.DASHBOARD) }
    var showPermissionsSheet by rememberSaveable { mutableStateOf(false) }
    var showThemeStudioSheet by rememberSaveable { mutableStateOf(false) }
    var pendingStartFirewallAfterConsent by rememberSaveable { mutableStateOf(false) }

    val vpnConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.refreshPermissions()
        if (result.resultCode == Activity.RESULT_OK && pendingStartFirewallAfterConsent) {
            viewModel.startFirewallAfterConsent()
        }
        pendingStartFirewallAfterConsent = false
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshPermissions()
    }

    val networkDetailPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.refreshPermissions()
        viewModel.refreshStats()
    }

    val usageSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.refreshStats()
    }

    // Re-sync permission state and usage buckets whenever returning from System Settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
        viewModel.refreshStats()
    }

    fun launchUsageAccessSettings() {
        val packageSpecificIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }
        val fallbackIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        val launched = runCatching {
            usageSettingsLauncher.launch(packageSpecificIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            runCatching { usageSettingsLauncher.launch(fallbackIntent) }
        }
    }

    fun launchNotificationRequest() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.refreshPermissions()
        }
    }

    fun launchVpnConsent(startAfterGrant: Boolean) {
        val consentIntent = viewModel.prepareVpnConsentIntent()
        if (consentIntent != null) {
            pendingStartFirewallAfterConsent = startAfterGrant
            vpnConsentLauncher.launch(consentIntent)
        } else {
            viewModel.refreshPermissions()
            if (startAfterGrant) {
                viewModel.startFirewallAfterConsent()
            }
        }
    }

    // Handle foreground launch actions triggered by quota / reboot notifications.
    LaunchedEffect(launchAction) {
        when (launchAction) {
            LaunchNotificationAction.START_FIREWALL -> {
                currentDestination = NetGuardDestination.DASHBOARD
                launchVpnConsent(startAfterGrant = true)
                onConsumeLaunchAction()
            }
            LaunchNotificationAction.OPEN_APPS_TAB -> {
                currentDestination = NetGuardDestination.APPS_CONTROL
                onConsumeLaunchAction()
            }
            null -> Unit
        }
    }

    NetGuardTheme(themeId = uiState.selectedThemeId, dynamicColor = false) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            val statusLabelRes = when {
                uiState.isFirewallActive && uiState.effectiveBlockedPackages.isEmpty() ->
                    R.string.firewall_status_idle
                uiState.isFirewallActive && uiState.isBlockingCurrentTransport ->
                    R.string.firewall_status_active
                else -> R.string.firewall_status_standby
            }
            val isActivelyProtecting =
                uiState.isFirewallActive && uiState.effectiveBlockedPackages.isNotEmpty() && uiState.isBlockingCurrentTransport

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = if (useNavigationRail) {
                    WindowInsets.safeDrawing
                } else {
                    WindowInsets(0, 0, 0, 0)
                },
                topBar = {
                    PrototypeHeaderBar(
                        activeThemeName = activeThemePreset.name,
                        statusBadgeText = stringResource(statusLabelRes),
                        isFirewallActive = isActivelyProtecting,
                        missingPermission = uiState.missingRequiredPermission,
                        onOpenPermissions = { showPermissionsSheet = true },
                        onOpenThemeStudio = { showThemeStudioSheet = true },
                        onRefreshStats = { viewModel.refreshStats() },
                    )
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (useNavigationRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                NavigationRailItem(
                                    selected = currentDestination == NetGuardDestination.DASHBOARD,
                                    onClick = { currentDestination = NetGuardDestination.DASHBOARD },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Dashboard,
                                            contentDescription = stringResource(R.string.nav_dashboard),
                                        )
                                    },
                                    label = { Text(stringResource(R.string.nav_dashboard)) },
                                    modifier = Modifier.testTag("rail_item_dashboard"),
                                )
                                NavigationRailItem(
                                    selected = currentDestination == NetGuardDestination.APPS_CONTROL,
                                    onClick = { currentDestination = NetGuardDestination.APPS_CONTROL },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Apps,
                                            contentDescription = stringResource(R.string.nav_apps_control),
                                        )
                                    },
                                    label = { Text(stringResource(R.string.nav_apps_control)) },
                                    modifier = Modifier.testTag("rail_item_apps"),
                                )
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                            when (currentDestination) {
                                NetGuardDestination.DASHBOARD -> {
                                    DashboardScreen(
                                        uiState = uiState,
                                        iconCache = viewModel.iconCache,
                                        onToggleFirewall = { enable ->
                                            val consentIntent = viewModel.requestFirewallToggle(enable)
                                            if (consentIntent != null) {
                                                pendingStartFirewallAfterConsent = true
                                                vpnConsentLauncher.launch(consentIntent)
                                            }
                                        },
                                        onSelectBlockNetworkMode = viewModel::setBlockNetworkMode,
                                        onSelectInterval = viewModel::selectInterval,
                                        onSelectDayOffset = viewModel::selectDayOffset,
                                        onUpdateDailyQuotaMb = viewModel::setDailyQuotaMb,
                                        onToggleAutoBlockOnBreach = viewModel::setAutoBlockOnQuotaBreach,
                                        onToggleAppBlocked = viewModel::togglePackageBlocked,
                                        onDismissVpnConflictNotice = viewModel::dismissVpnConflictNotice,
                                        onDismissVpnError = viewModel::dismissVpnError,
                                        onNavigateToApps = {
                                            currentDestination = NetGuardDestination.APPS_CONTROL
                                        },
                                        onOpenPermissions = { showPermissionsSheet = true },
                                        onRequestNetworkDetails = {
                                            networkDetailPermissionLauncher.launch(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                                    Manifest.permission.READ_PHONE_STATE,
                                                ),
                                            )
                                        },
                                    )
                                }

                                NetGuardDestination.APPS_CONTROL -> {
                                    AppsControlScreen(
                                        uiState = uiState,
                                        iconCache = viewModel.iconCache,
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onSelectFilterMode = viewModel::setAppFilterMode,
                                        onToggleShowSystemApps = viewModel::toggleShowSystemApps,
                                        onToggleSortByUsage = viewModel::toggleSortByUsage,
                                        onToggleAppBlocked = viewModel::togglePackageBlocked,
                                        onToggleAppQuotaBlocked = viewModel::toggleQuotaBlockPackage,
                                        onClearAllBlocked = viewModel::clearAllBlockedPackages,
                                        onNavigateBack = {
                                            currentDestination = NetGuardDestination.DASHBOARD
                                        },
                                    )
                                }
                            }

                            if (uiState.isLoading) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.TopCenter),
                                )
                            }
                        }
                    }

                    if (!useNavigationRail) {
                        FloatingPillDock(
                            currentDestination = currentDestination,
                            onSelectDestination = { currentDestination = it },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 14.dp),
                        )
                    }
                }
            }
        }

        if (showPermissionsSheet) {
            PermissionsOnboardingSheet(
                hasUsageAccess = uiState.hasUsageAccess,
                hasVpnConsent = uiState.hasVpnConsent,
                hasNotificationPermission = uiState.hasNotificationPermission,
                onRequestUsageAccess = ::launchUsageAccessSettings,
                onRequestVpnConsent = { launchVpnConsent(startAfterGrant = false) },
                onRequestNotifications = ::launchNotificationRequest,
                onDismiss = { showPermissionsSheet = false },
            )
        }

        if (showThemeStudioSheet) {
            ThemeStudioSheet(
                selectedThemeId = uiState.selectedThemeId,
                onSelectTheme = { themeId ->
                    viewModel.setSelectedThemeId(themeId)
                    showThemeStudioSheet = false
                },
                onDismiss = { showThemeStudioSheet = false },
            )
        }
    }
}

@Composable
private fun PrototypeHeaderBar(
    activeThemeName: String,
    statusBadgeText: String,
    isFirewallActive: Boolean,
    missingPermission: Boolean,
    onOpenPermissions: () -> Unit,
    onOpenThemeStudio: () -> Unit,
    onRefreshStats: () -> Unit,
) {
    val c = ShieldTheme.colors
    Surface(
        color = c.bgApp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = onOpenPermissions,
                    shape = CircleShape,
                    color = c.bgElevated,
                    border = BorderStroke(1.dp, c.borderSubtle),
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("top_bar_permissions_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = stringResource(R.string.cd_open_permissions),
                            tint = if (missingPermission) c.danger else c.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.dashboard_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = c.textMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isFirewallActive) c.okTint else c.bgElevated,
                        border = BorderStroke(
                            1.dp,
                            if (isFirewallActive) c.okBorder else c.borderSubtle,
                        ),
                    ) {
                        Text(
                            text = statusBadgeText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = if (isFirewallActive) c.ok else c.textMuted,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }

                Surface(
                    onClick = onOpenThemeStudio,
                    shape = RoundedCornerShape(50),
                    color = c.bgElevated,
                    border = BorderStroke(1.dp, c.borderSubtle),
                    modifier = Modifier
                        .height(36.dp)
                        .widthIn(max = 128.dp)
                        .testTag("top_bar_theme_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = stringResource(R.string.cd_open_theme_studio),
                            tint = c.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = activeThemeName,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = c.textMain,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    onClick = onRefreshStats,
                    shape = CircleShape,
                    color = c.bgElevated,
                    border = BorderStroke(1.dp, c.borderSubtle),
                    modifier = Modifier
                        .size(38.dp)
                        .testTag("top_bar_refresh_button"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh_stats),
                            tint = c.textMain,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = c.dividerInner)
        }
    }
}

@Composable
private fun FloatingPillDock(
    currentDestination: NetGuardDestination,
    onSelectDestination: (NetGuardDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ShieldTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = c.bgDock,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, c.dockBorder),
    ) {
        Row(
            modifier = Modifier.padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DockPillButton(
                selected = currentDestination == NetGuardDestination.DASHBOARD,
                label = stringResource(R.string.nav_dashboard),
                icon = Icons.Rounded.Dashboard,
                onClick = { onSelectDestination(NetGuardDestination.DASHBOARD) },
                modifier = Modifier.testTag("nav_item_dashboard"),
            )
            DockPillButton(
                selected = currentDestination == NetGuardDestination.APPS_CONTROL,
                label = stringResource(R.string.nav_apps_control),
                icon = Icons.Rounded.Apps,
                onClick = { onSelectDestination(NetGuardDestination.APPS_CONTROL) },
                modifier = Modifier.testTag("nav_item_apps"),
            )
        }
    }
}

@Composable
private fun DockPillButton(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ShieldTheme.colors
    Surface(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) c.activePillBg else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, c.activePillBorder) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) c.accent else c.textMuted,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) c.accent else c.textMuted,
            )
        }
    }
}
