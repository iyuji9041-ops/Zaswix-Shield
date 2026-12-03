package com.zaswix.shield.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zaswix.shield.R
import com.zaswix.shield.ui.screens.AppsControlScreen
import com.zaswix.shield.ui.screens.DashboardScreen
import com.zaswix.shield.ui.screens.PermissionsOnboardingSheet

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

    var currentDestination by rememberSaveable { mutableStateOf(NetGuardDestination.DASHBOARD) }
    var showPermissionsSheet by rememberSaveable { mutableStateOf(false) }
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

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = when (currentDestination) {
                                NetGuardDestination.DASHBOARD -> stringResource(R.string.dashboard_title)
                                NetGuardDestination.APPS_CONTROL -> stringResource(R.string.apps_screen_title)
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { showPermissionsSheet = true },
                            modifier = Modifier.testTag("top_bar_permissions_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = stringResource(R.string.cd_open_permissions),
                                tint = if (uiState.missingRequiredPermission) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.refreshStats() },
                            modifier = Modifier.testTag("top_bar_refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.cd_refresh_stats),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        NavigationBarItem(
                            selected = currentDestination == NetGuardDestination.DASHBOARD,
                            onClick = { currentDestination = NetGuardDestination.DASHBOARD },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Dashboard,
                                    contentDescription = stringResource(R.string.nav_dashboard),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_dashboard)) },
                            modifier = Modifier.testTag("nav_item_dashboard"),
                        )
                        NavigationBarItem(
                            selected = currentDestination == NetGuardDestination.APPS_CONTROL,
                            onClick = { currentDestination = NetGuardDestination.APPS_CONTROL },
                            icon = {
                                Icon(
                                    imageVector = Icons.Rounded.Apps,
                                    contentDescription = stringResource(R.string.nav_apps_control),
                                )
                            },
                            label = { Text(stringResource(R.string.nav_apps_control)) },
                            modifier = Modifier.testTag("nav_item_apps"),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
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
                                onToggleShowSystemApps = viewModel::toggleShowSystemApps,
                                onToggleShowBlockedOnly = viewModel::toggleShowBlockedOnly,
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
}
