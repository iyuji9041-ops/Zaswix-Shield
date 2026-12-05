package com.zaswix.shield.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.zaswix.shield.R
import com.zaswix.shield.data.firewall.BlockNetworkMode
import com.zaswix.shield.data.network.NetKind
import com.zaswix.shield.data.network.NetUsageRow
import com.zaswix.shield.data.stats.AppIconCache
import com.zaswix.shield.data.stats.ByteFormatters
import com.zaswix.shield.data.stats.TrafficBreakdown
import com.zaswix.shield.data.stats.UsageInterval
import com.zaswix.shield.ui.NetGuardUiState
import com.zaswix.shield.ui.components.AppDetailCard
import com.zaswix.shield.ui.theme.MetricLargeStyle
import com.zaswix.shield.ui.theme.MetricMediumStyle
import com.zaswix.shield.ui.theme.MetricSmallStyle
import com.zaswix.shield.ui.theme.ShieldActivePillBg
import com.zaswix.shield.ui.theme.ShieldActivePillBorder
import com.zaswix.shield.ui.theme.ShieldAmber
import com.zaswix.shield.ui.theme.ShieldBg
import com.zaswix.shield.ui.theme.ShieldBorder
import com.zaswix.shield.ui.theme.ShieldCoral
import com.zaswix.shield.ui.theme.ShieldCoralBg
import com.zaswix.shield.ui.theme.ShieldElevated
import com.zaswix.shield.ui.theme.ShieldInnerDivider
import com.zaswix.shield.ui.theme.ShieldMuted
import com.zaswix.shield.ui.theme.ShieldOnPeach
import com.zaswix.shield.ui.theme.ShieldOnSage
import com.zaswix.shield.ui.theme.ShieldPeach
import com.zaswix.shield.ui.theme.ShieldSage
import com.zaswix.shield.ui.theme.ShieldSageBg
import com.zaswix.shield.ui.theme.ShieldSageBorder
import com.zaswix.shield.ui.theme.ShieldSubtextPill
import com.zaswix.shield.ui.theme.ShieldSurface
import com.zaswix.shield.ui.theme.ShieldSwitchOutline
import com.zaswix.shield.ui.theme.ShieldText
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Primary overview screen matching the prototype HTML Pill UI: 32.dp hero Local Firewall
 * capsule, capsule stat pills, full-capsule interval selector, 28.dp Mobile/Wi-Fi tiles with
 * DL/UL pills, 30.dp combined Quota + Network Usage card, 28.dp Breach Guard card, and
 * full-capsule Top Data Consumers list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    uiState: NetGuardUiState,
    iconCache: AppIconCache,
    onToggleFirewall: (Boolean) -> Unit,
    onSelectBlockNetworkMode: (BlockNetworkMode) -> Unit,
    onSelectInterval: (UsageInterval) -> Unit,
    onUpdateDailyQuotaMb: (Long) -> Unit,
    onToggleAutoBlockOnBreach: (Boolean) -> Unit,
    onToggleAppBlocked: (String) -> Unit,
    onDismissVpnConflictNotice: () -> Unit,
    onDismissVpnError: () -> Unit,
    onNavigateToApps: () -> Unit,
    onOpenPermissions: () -> Unit,
    onRequestNetworkDetails: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showQuotaDialog by rememberSaveable { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp)
                .testTag("dashboard_list"),
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = 12.dp,
                bottom = 104.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!uiState.hasUsageAccess) {
                item(key = "usage_access_banner") {
                    UsageAccessBannerCard(onOpenPermissions = onOpenPermissions)
                }
            }

            if (uiState.vpnErrorMessage != null) {
                item(key = "vpn_error_banner") {
                    VpnErrorBannerCard(
                        message = uiState.vpnErrorMessage,
                        onDismiss = onDismissVpnError,
                    )
                }
            }

            if (uiState.showVpnConflictNotice) {
                item(key = "vpn_conflict_notice_card") {
                    VpnConflictNoticeCard(onDismiss = onDismissVpnConflictNotice)
                }
            }

            item(key = "firewall_master_card") {
                FirewallMasterCard(
                    isActive = uiState.isFirewallActive,
                    isBlockingCurrentTransport = uiState.isBlockingCurrentTransport,
                    effectiveBlockedCount = uiState.effectiveBlockedPackages.size,
                    droppedPackets = uiState.droppedPacketCount,
                    blockNetworkMode = uiState.blockNetworkMode,
                    onToggleFirewall = onToggleFirewall,
                    onSelectBlockNetworkMode = onSelectBlockNetworkMode,
                )
            }

            item(key = "interval_selector") {
                IntervalSelectorRow(
                    selected = uiState.selectedInterval,
                    onSelect = onSelectInterval,
                )
            }

            item(key = "usage_summary_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TrafficSummaryCard(
                        title = stringResource(R.string.card_mobile_data),
                        breakdown = uiState.totalMobile,
                        icon = Icons.Rounded.SignalCellularAlt,
                        accentTint = ShieldPeach,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mobile_usage_card"),
                    )
                    TrafficSummaryCard(
                        title = stringResource(R.string.card_wifi_data),
                        breakdown = uiState.totalWifi,
                        icon = Icons.Rounded.Wifi,
                        accentTint = ShieldAmber,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wifi_usage_card"),
                    )
                }
            }

            item(key = "daily_quota_card") {
                DailyQuotaAndNetworkCard(
                    todayMobileBytes = uiState.todayMobileBytes,
                    dailyQuotaMb = uiState.dailyQuotaMb,
                    progress = uiState.dailyQuotaProgress,
                    isBreached = uiState.isQuotaBreached,
                    networkRows = uiState.networkBreakdown,
                    hasNetworkPermission = uiState.hasNetworkDetailPermission,
                    onEditQuotaClick = { showQuotaDialog = true },
                    onRequestNetworkPermissions = onRequestNetworkDetails,
                )
            }

            item(key = "auto_enable_breach_card") {
                AutoEnableBreachCard(
                    autoBlockOnBreach = uiState.autoBlockOnQuotaBreach,
                    onToggleAutoBlock = onToggleAutoBlockOnBreach,
                )
            }

            item(key = "top_apps_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.top_apps_section_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = ShieldText,
                    )
                    Surface(
                        onClick = onNavigateToApps,
                        shape = RoundedCornerShape(50),
                        color = ShieldElevated,
                        border = BorderStroke(1.dp, ShieldBorder),
                        modifier = Modifier.testTag("top_apps_manage_all_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.top_apps_view_all),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = ShieldPeach,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            if (uiState.topConsumers.isEmpty()) {
                item(key = "empty_top_apps") {
                    EmptyUsageCard()
                }
            } else {
                items(
                    items = uiState.topConsumers,
                    key = { "top_${it.packageName}" },
                ) { app ->
                    AppDetailCard(
                        app = app,
                        iconCache = iconCache,
                        isBlocked = app.packageName in uiState.blockedPackages,
                        isQuotaBlocked = app.packageName in uiState.quotaBlockPackages,
                        maxUsageBytes = uiState.maxAppUsageBytes,
                        showPackageName = false,
                        onToggleBlocked = { onToggleAppBlocked(app.packageName) },
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showQuotaDialog) {
        DailyQuotaEditDialog(
            currentQuotaMb = uiState.dailyQuotaMb,
            onDismiss = { showQuotaDialog = false },
            onSave = { newQuotaMb ->
                onUpdateDailyQuotaMb(newQuotaMb)
                showQuotaDialog = false
            },
        )
    }
}

@Composable
private fun UsageAccessBannerCard(onOpenPermissions: () -> Unit) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("usage_access_banner"),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ShieldSurface),
        border = BorderStroke(1.dp, ShieldPeach.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = ShieldPeach,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.usage_access_banner_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = ShieldText,
                )
                Text(
                    text = stringResource(R.string.usage_access_banner_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = ShieldMuted,
                )
            }
            Surface(
                onClick = onOpenPermissions,
                shape = RoundedCornerShape(50),
                color = ShieldPeach,
                modifier = Modifier.testTag("banner_configure_permissions_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_configure),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = ShieldOnPeach,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun VpnConflictNoticeCard(onDismiss: () -> Unit) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vpn_conflict_notice_card"),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ShieldSurface),
        border = BorderStroke(1.dp, ShieldBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = ShieldPeach,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.vpn_single_slot_notice),
                style = MaterialTheme.typography.bodySmall,
                color = ShieldMuted,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_vpn_conflict_notice_button"),
            ) {
                Text(text = stringResource(R.string.action_got_it), color = ShieldPeach)
            }
        }
    }
}

@Composable
private fun VpnErrorBannerCard(
    message: String,
    onDismiss: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vpn_error_banner"),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ShieldCoralBg),
        border = BorderStroke(1.dp, ShieldCoral.copy(alpha = 0.65f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = ShieldCoral,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = ShieldText,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_dismiss), color = ShieldCoral)
            }
        }
    }
}

@Composable
private fun FirewallMasterCard(
    isActive: Boolean,
    isBlockingCurrentTransport: Boolean,
    effectiveBlockedCount: Int,
    droppedPackets: Long,
    blockNetworkMode: BlockNetworkMode,
    onToggleFirewall: (Boolean) -> Unit,
    onSelectBlockNetworkMode: (BlockNetworkMode) -> Unit,
) {
    val isActivelyProtecting = isActive && effectiveBlockedCount > 0 && isBlockingCurrentTransport
    val statusBadgeRes = when {
        isActive && effectiveBlockedCount == 0 -> R.string.firewall_status_idle
        isActivelyProtecting -> R.string.firewall_status_active
        else -> R.string.firewall_status_standby
    }

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("firewall_master_card"),
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ShieldSurface),
        border = BorderStroke(1.dp, ShieldBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isActivelyProtecting) ShieldSageBg else ShieldElevated,
                        border = BorderStroke(
                            1.dp,
                            if (isActivelyProtecting) ShieldSageBorder else ShieldBorder,
                        ),
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isActivelyProtecting) {
                                    Icons.Rounded.VerifiedUser
                                } else {
                                    Icons.Rounded.GppMaybe
                                },
                                contentDescription = stringResource(R.string.cd_firewall_shield),
                                tint = if (isActivelyProtecting) ShieldSage else ShieldPeach,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.firewall_card_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = ShieldText,
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (isActivelyProtecting) ShieldSageBg else ShieldElevated,
                                border = BorderStroke(
                                    1.dp,
                                    if (isActivelyProtecting) ShieldSageBorder else ShieldBorder,
                                ),
                            ) {
                                Text(
                                    text = stringResource(statusBadgeRes),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = if (isActivelyProtecting) ShieldSage else ShieldMuted,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                                )
                            }
                        }

                        Text(
                            text = when {
                                isActive && effectiveBlockedCount == 0 ->
                                    stringResource(R.string.firewall_status_idle_no_apps)
                                isActivelyProtecting ->
                                    stringResource(
                                        R.string.firewall_status_active_detail,
                                        effectiveBlockedCount,
                                    )
                                isActive && effectiveBlockedCount > 0 ->
                                    stringResource(
                                        R.string.firewall_status_waiting_network,
                                        stringResource(blockNetworkMode.labelRes),
                                        effectiveBlockedCount,
                                    )
                                else ->
                                    stringResource(R.string.firewall_status_inactive_detail)
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = ShieldMuted,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Switch(
                    checked = isActive,
                    onCheckedChange = onToggleFirewall,
                    modifier = Modifier.testTag("firewall_master_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ShieldOnSage,
                        checkedTrackColor = ShieldSage,
                        checkedBorderColor = ShieldSage,
                        uncheckedThumbColor = ShieldMuted,
                        uncheckedTrackColor = ShieldElevated,
                        uncheckedBorderColor = ShieldSwitchOutline,
                    ),
                )
            }

            // Full Capsule Stat Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                InlineStatPill(
                    label = stringResource(R.string.firewall_blocked_apps_label),
                    value = effectiveBlockedCount.toString(),
                    modifier = Modifier.weight(1f),
                )
                InlineStatPill(
                    label = stringResource(R.string.firewall_dropped_packets_label),
                    value = ByteFormatters.formatPacketCount(droppedPackets),
                    modifier = Modifier.weight(1f),
                )
            }

            // Block on 3-Segment Full Capsule Pill Selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.firewall_block_network_label),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = ShieldMuted,
                    modifier = Modifier.padding(start = 4.dp),
                )

                CapsuleSegmentedControl(
                    items = BlockNetworkMode.entries,
                    selectedItem = blockNetworkMode,
                    onSelectItem = onSelectBlockNetworkMode,
                    labelProvider = { stringResource(it.labelRes) },
                    itemTestTag = { "block_network_mode_${it.name.lowercase()}" },
                    trackColor = ShieldBg,
                    itemHeight = 32.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("block_network_mode_row"),
                )
            }
        }
    }
}

@Composable
private fun InlineStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = ShieldElevated,
        border = BorderStroke(1.dp, ShieldBorder),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = ShieldMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = value,
                style = MetricMediumStyle.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                ),
                color = ShieldText,
            )
        }
    }
}

@Composable
private fun IntervalSelectorRow(
    selected: UsageInterval,
    onSelect: (UsageInterval) -> Unit,
) {
    CapsuleSegmentedControl(
        items = UsageInterval.entries,
        selectedItem = selected,
        onSelectItem = onSelect,
        labelProvider = { stringResource(it.labelRes) },
        itemTestTag = { "interval_button_${it.name.lowercase()}" },
        trackColor = ShieldSurface,
        itemHeight = 36.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("interval_segmented_row"),
    )
}

@Composable
private fun <T> CapsuleSegmentedControl(
    items: List<T>,
    selectedItem: T,
    onSelectItem: (T) -> Unit,
    labelProvider: @Composable (T) -> String,
    itemTestTag: (T) -> String,
    trackColor: Color,
    itemHeight: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = trackColor,
        border = BorderStroke(1.dp, ShieldBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val isSelected = item == selectedItem
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(itemHeight)
                        .clip(RoundedCornerShape(50))
                        .clickable { onSelectItem(item) }
                        .testTag(itemTestTag(item)),
                    shape = RoundedCornerShape(50),
                    color = if (isSelected) ShieldActivePillBg else Color.Transparent,
                    border = if (isSelected) BorderStroke(1.dp, ShieldActivePillBorder) else null,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = ShieldPeach,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                        }
                        Text(
                            text = labelProvider(item),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (isSelected) ShieldPeach else ShieldMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrafficSummaryCard(
    title: String,
    breakdown: TrafficBreakdown,
    icon: ImageVector,
    accentTint: Color,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ShieldSurface),
        border = BorderStroke(1.dp, ShieldBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(ShieldElevated)
                        .border(1.dp, ShieldBorder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentTint,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = ShieldMuted,
                    maxLines = 1,
                )
            }

            Text(
                text = ByteFormatters.formatBytes(breakdown.totalBytes),
                style = MetricLargeStyle.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                ),
                color = ShieldText,
                maxLines = 1,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MetricChipBadge(
                    text = stringResource(
                        R.string.label_received_short,
                        ByteFormatters.formatBytes(breakdown.rxBytes),
                    ),
                )
                MetricChipBadge(
                    text = stringResource(
                        R.string.label_transmitted_short,
                        ByteFormatters.formatBytes(breakdown.txBytes),
                    ),
                )
            }
        }
    }
}

@Composable
private fun MetricChipBadge(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = ShieldElevated,
        border = BorderStroke(1.dp, ShieldBorder),
    ) {
        Text(
            text = text,
            style = MetricSmallStyle.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = ShieldSubtextPill,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun DailyQuotaAndNetworkCard(
    todayMobileBytes: Long,
    dailyQuotaMb: Long,
    progress: Float,
    isBreached: Boolean,
    networkRows: List<NetUsageRow>,
    hasNetworkPermission: Boolean,
    onEditQuotaClick: () -> Unit,
    onRequestNetworkPermissions: () -> Unit,
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = spring(stiffness = 280f),
        label = "daily_quota_progress",
    )

    val statusText = when {
        isBreached -> stringResource(R.string.quota_status_exceeded)
        progress >= 0.75f -> stringResource(R.string.quota_status_warning)
        else -> stringResource(R.string.quota_status_ok)
    }

    val progressColor = when {
        isBreached -> ShieldCoral
        progress >= 0.75f -> ShieldAmber
        else -> ShieldSage
    }

    val percentUsed = (progress * 100f).roundToInt().coerceIn(0, 100)

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("daily_quota_card"),
        shape = RoundedCornerShape(30.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ShieldSurface),
        border = BorderStroke(1.dp, ShieldBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.quota_card_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = ShieldText,
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = progressColor,
                    )
                }

                Surface(
                    onClick = onEditQuotaClick,
                    shape = RoundedCornerShape(50),
                    color = ShieldActivePillBg,
                    border = BorderStroke(1.dp, ShieldActivePillBorder),
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("edit_quota_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.cd_quota_settings),
                            tint = ShieldPeach,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.quota_edit_button),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = ShieldPeach,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(ShieldElevated)
                        .border(1.dp, ShieldBorder, RoundedCornerShape(50))
                        .padding(1.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress.coerceAtLeast(0.02f))
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(progressColor),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            R.string.quota_usage_summary,
                            ByteFormatters.formatBytes(todayMobileBytes),
                            ByteFormatters.formatMb(dailyQuotaMb),
                        ),
                        style = MetricSmallStyle.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = ShieldSubtextPill,
                    )
                    Text(
                        text = "$percentUsed%",
                        style = MetricSmallStyle.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = progressColor,
                    )
                }
            }

            HorizontalDivider(thickness = 1.dp, color = ShieldInnerDivider)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("network_breakdown_card"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.net_breakdown_title),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = ShieldText,
                )

                if (networkRows.isEmpty()) {
                    Text(
                        text = stringResource(R.string.net_breakdown_empty),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                        color = ShieldMuted,
                    )
                } else {
                    val maxBytes = networkRows.maxOf { it.totalBytes }.coerceAtLeast(1L)
                    networkRows.forEach { row ->
                        val isWifi = row.kind == NetKind.WIFI
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isWifi) Icons.Rounded.Wifi else Icons.Rounded.SignalCellularAlt,
                                        contentDescription = null,
                                        tint = if (isWifi) ShieldAmber else ShieldPeach,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = row.name,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                        ),
                                        color = ShieldSubtextPill,
                                        maxLines = 1,
                                    )
                                }
                                Text(
                                    text = ByteFormatters.formatBytes(row.totalBytes),
                                    style = MetricSmallStyle.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = ShieldText,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (row.totalBytes.toFloat() / maxBytes.toFloat()).coerceIn(0.04f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = if (isWifi) ShieldAmber else ShieldPeach,
                                trackColor = ShieldElevated,
                                strokeCap = StrokeCap.Round,
                            )
                        }
                    }
                }

                if (!hasNetworkPermission) {
                    Text(
                        text = stringResource(R.string.net_breakdown_permission_hint),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                        color = ShieldMuted,
                    )
                    FilledTonalButton(onClick = onRequestNetworkPermissions) {
                        Text(text = stringResource(R.string.net_breakdown_permission_button))
                    }
                }

                Text(
                    text = stringResource(R.string.net_breakdown_note),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                    color = ShieldMuted,
                )
            }
        }
    }
}

@Composable
private fun AutoEnableBreachCard(
    autoBlockOnBreach: Boolean,
    onToggleAutoBlock: (Boolean) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ShieldSurface),
        border = BorderStroke(1.dp, ShieldBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = ShieldElevated,
                border = BorderStroke(1.dp, ShieldBorder),
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        tint = ShieldAmber,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = stringResource(R.string.quota_auto_block_label),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = ShieldText,
                )
                Text(
                    text = stringResource(R.string.quota_auto_block_desc),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                    color = ShieldMuted,
                )
            }

            Switch(
                checked = autoBlockOnBreach,
                onCheckedChange = onToggleAutoBlock,
                modifier = Modifier.testTag("auto_block_quota_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = ShieldOnPeach,
                    checkedTrackColor = ShieldPeach,
                    checkedBorderColor = ShieldPeach,
                    uncheckedThumbColor = ShieldMuted,
                    uncheckedTrackColor = ShieldElevated,
                    uncheckedBorderColor = ShieldSwitchOutline,
                ),
            )
        }
    }
}

@Composable
private fun EmptyUsageCard() {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = ShieldSurface),
        border = BorderStroke(1.dp, ShieldBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.DataUsage,
                contentDescription = null,
                tint = ShieldMuted,
                modifier = Modifier.size(30.dp),
            )
            Text(
                text = stringResource(R.string.empty_usage_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = ShieldText,
            )
            Text(
                text = stringResource(R.string.empty_usage_body),
                style = MaterialTheme.typography.bodySmall,
                color = ShieldMuted,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DailyQuotaEditDialog(
    currentQuotaMb: Long,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit,
) {
    var inputText by remember(currentQuotaMb) { mutableStateOf(currentQuotaMb.toString()) }
    val parsedValue = inputText.toLongOrNull()
    val isValid = parsedValue != null && parsedValue in 10L..102_400L
    val sliderMb = (parsedValue ?: currentQuotaMb).coerceIn(256L, 15_360L).toFloat()
    val presets = listOf(1024L, 2048L, 5120L, 10_240L)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(34.dp),
            color = ShieldSurface,
            border = BorderStroke(1.dp, ShieldBorder),
            shadowElevation = 24.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.quota_dialog_title),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = ShieldText,
                        )
                        Text(
                            text = stringResource(R.string.quota_dialog_hint),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = ShieldMuted,
                        )
                    }
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = ShieldElevated,
                        border = BorderStroke(1.dp, ShieldBorder),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_cancel),
                                tint = ShieldMuted,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                // Live Slider Readout Pill
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ShieldBg,
                    border = BorderStroke(1.dp, ShieldBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.quota_card_title),
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                            color = ShieldMuted,
                        )
                        Text(
                            text = parsedValue?.let(ByteFormatters::formatMb) ?: "--",
                            style = MetricMediumStyle.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = ShieldPeach,
                        )
                    }
                }

                Slider(
                    value = sliderMb,
                    onValueChange = { raw ->
                        val snapped = ((raw / 256f).roundToLong() * 256L).coerceIn(256L, 15_360L)
                        inputText = snapped.toString()
                    },
                    valueRange = 256f..15_360f,
                    colors = SliderDefaults.colors(
                        thumbColor = ShieldPeach,
                        activeTrackColor = ShieldPeach,
                        inactiveTrackColor = ShieldElevated,
                    ),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presets.forEach { presetMb ->
                        val selected = parsedValue == presetMb
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .clickable { inputText = presetMb.toString() }
                                .testTag("quota_preset_$presetMb"),
                            shape = RoundedCornerShape(50),
                            color = if (selected) ShieldActivePillBg else ShieldElevated,
                            border = BorderStroke(
                                1.dp,
                                if (selected) ShieldActivePillBorder else ShieldBorder,
                            ),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 7.dp),
                            ) {
                                Text(
                                    text = ByteFormatters.formatMb(presetMb),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = if (selected) ShieldPeach else ShieldSubtextPill,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { raw ->
                        if (raw.all { it.isDigit() } && raw.length <= 6) {
                            inputText = raw
                        }
                    },
                    label = { Text(stringResource(R.string.quota_dialog_hint)) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = inputText.isNotEmpty() && !isValid,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ShieldPeach,
                        unfocusedBorderColor = ShieldBorder,
                        focusedTextColor = ShieldText,
                        unfocusedTextColor = ShieldText,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quota_mb_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            color = ShieldMuted,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { parsedValue?.let(onSave) },
                        enabled = isValid,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ShieldPeach,
                            contentColor = ShieldOnPeach,
                        ),
                        modifier = Modifier.testTag("quota_dialog_save_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.action_save),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
