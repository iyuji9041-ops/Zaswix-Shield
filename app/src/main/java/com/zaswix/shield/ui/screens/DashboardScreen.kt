package com.zaswix.shield.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import kotlin.math.roundToInt

/**
 * Primary overview screen implementing the prototype layout: master firewall control,
 * pill interval selector, Mobile/Wi-Fi cards with DL/UL pills, combined Daily Mobile Quota +
 * Usage by network card, standalone breach auto-enable card, and Top Data Consumers.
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
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TrafficSummaryCard(
                        title = stringResource(R.string.card_mobile_data),
                        breakdown = uiState.totalMobile,
                        icon = Icons.Rounded.SignalCellularAlt,
                        accentTint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mobile_usage_card"),
                    )
                    TrafficSummaryCard(
                        title = stringResource(R.string.card_wifi_data),
                        breakdown = uiState.totalWifi,
                        icon = Icons.Rounded.Wifi,
                        accentTint = MaterialTheme.colorScheme.tertiary,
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
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.top_apps_section_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Surface(
                        onClick = onNavigateToApps,
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        ),
                        modifier = Modifier.testTag("top_apps_manage_all_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.top_apps_view_all),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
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
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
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
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.usage_access_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.usage_access_banner_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                onClick = onOpenPermissions,
                modifier = Modifier.testTag("banner_configure_permissions_button"),
            ) {
                Text(text = stringResource(R.string.action_configure))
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
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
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
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = stringResource(R.string.vpn_single_slot_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_vpn_conflict_notice_button"),
            ) {
                Text(text = stringResource(R.string.action_got_it))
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
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f)),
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
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_dismiss))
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
    val containerColor = if (isActivelyProtecting) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    val statusBadgeRes = when {
        isActive && effectiveBlockedCount == 0 -> R.string.firewall_status_idle
        isActivelyProtecting -> R.string.firewall_status_active
        else -> R.string.firewall_status_standby
    }

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("firewall_master_card"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = containerColor),
        border = BorderStroke(
            width = 1.dp,
            color = if (isActivelyProtecting) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isActivelyProtecting) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        ),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isActivelyProtecting) {
                                    Icons.Rounded.VerifiedUser
                                } else {
                                    Icons.Rounded.GppMaybe
                                },
                                contentDescription = stringResource(R.string.cd_firewall_shield),
                                tint = if (isActivelyProtecting) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.firewall_card_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (isActivelyProtecting) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = stringResource(statusBadgeRes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isActivelyProtecting) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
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
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Switch(
                    checked = isActive,
                    onCheckedChange = onToggleFirewall,
                    modifier = Modifier.testTag("firewall_master_switch"),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Horizontal inline stat pills matching prototype ("Blocked apps   0" | "Dropped pkts   0")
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

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.firewall_block_network_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))

            val modes = BlockNetworkMode.entries
            CapsuleSegmentedControl(
                items = modes,
                selectedItem = blockNetworkMode,
                onSelectItem = onSelectBlockNetworkMode,
                labelProvider = { stringResource(it.labelRes) },
                itemTestTag = { "block_network_mode_${it.name.lowercase()}" },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("block_network_mode_row"),
            )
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
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = value,
                style = MetricMediumStyle.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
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
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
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
                        .clip(RoundedCornerShape(50))
                        .clickable { onSelectItem(item) }
                        .testTag(itemTestTag(item)),
                    shape = RoundedCornerShape(50),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    border = if (isSelected) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    } else {
                        null
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                        }
                        Text(
                            text = labelProvider(item),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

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
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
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
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accentTint,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            Text(
                text = ByteFormatters.formatBytes(breakdown.totalBytes),
                style = MetricLargeStyle.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Text(
            text = text,
            style = MetricSmallStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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
        progress >= 0.8f -> stringResource(R.string.quota_status_warning)
        else -> stringResource(R.string.quota_status_ok)
    }

    val progressColor = when {
        isBreached -> MaterialTheme.colorScheme.error
        progress >= 0.8f -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    val percentUsed = (progress * 100f).roundToInt().coerceIn(0, 100)

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("daily_quota_card"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = progressColor,
                    )
                }

                Surface(
                    onClick = onEditQuotaClick,
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    ),
                    modifier = Modifier.testTag("edit_quota_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.cd_quota_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = stringResource(R.string.quota_edit_button),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = progressColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                )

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
                        style = MetricSmallStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "$percentUsed%",
                        style = MetricSmallStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = progressColor,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("network_breakdown_card"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.net_breakdown_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (networkRows.isEmpty()) {
                    Text(
                        text = stringResource(R.string.net_breakdown_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val maxBytes = networkRows.maxOf { it.totalBytes }.coerceAtLeast(1L)
                    networkRows.forEach { row ->
                        val tint = if (row.kind == NetKind.WIFI) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (row.kind == NetKind.WIFI) {
                                        Icons.Rounded.Wifi
                                    } else {
                                        Icons.Rounded.SignalCellularAlt
                                    },
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = row.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = ByteFormatters.formatBytes(row.totalBytes),
                                    style = MetricSmallStyle.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { row.totalBytes.toFloat() / maxBytes.toFloat() },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = tint,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                strokeCap = StrokeCap.Round,
                            )
                        }
                    }
                }

                if (!hasNetworkPermission) {
                    Text(
                        text = stringResource(R.string.net_breakdown_permission_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(onClick = onRequestNetworkPermissions) {
                        Text(text = stringResource(R.string.net_breakdown_permission_button))
                    }
                }

                Text(
                    text = stringResource(R.string.net_breakdown_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                ),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (autoBlockOnBreach) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.quota_auto_block_label),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.quota_auto_block_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Switch(
                checked = autoBlockOnBreach,
                onCheckedChange = onToggleAutoBlock,
                modifier = Modifier.testTag("auto_block_quota_switch"),
            )
        }
    }
}

@Composable
private fun EmptyUsageCard() {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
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
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = stringResource(R.string.empty_usage_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.empty_usage_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val presets = listOf(250L, 500L, 1024L, 2048L, 5120L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.quota_dialog_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { raw ->
                        if (raw.all { it.isDigit() } && raw.length <= 6) {
                            inputText = raw
                        }
                    },
                    label = { Text(stringResource(R.string.quota_dialog_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = inputText.isNotEmpty() && !isValid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quota_mb_input"),
                )

                Text(
                    text = stringResource(R.string.quota_dialog_presets),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presets.forEach { presetMb ->
                        FilterChip(
                            selected = parsedValue == presetMb,
                            onClick = { inputText = presetMb.toString() },
                            label = { Text(ByteFormatters.formatMb(presetMb)) },
                            modifier = Modifier.testTag("quota_preset_$presetMb"),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { parsedValue?.let(onSave) },
                enabled = isValid,
                modifier = Modifier.testTag("quota_dialog_save_button"),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
