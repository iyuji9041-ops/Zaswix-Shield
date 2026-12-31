package com.zaswix.shield.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zaswix.shield.R
import com.zaswix.shield.data.stats.AppIconCache
import com.zaswix.shield.data.stats.AppNetworkUsage
import com.zaswix.shield.data.stats.ByteFormatters
import com.zaswix.shield.ui.theme.MetricMediumStyle
import com.zaswix.shield.ui.theme.MetricSmallStyle
import com.zaswix.shield.ui.theme.ShieldTheme

/**
 * Full-capsule pill application card matching the prototype HTML layout: 40.dp circular app
 * badge, inline Allowed/Blocked pill, Mobile/Wi-Fi telemetry row, 6.dp usage progress pill,
 * firewall block switch (ON = Red Blocked), and tap-to-expand per-app quota auto-block rules.
 */
@Composable
fun AppDetailCard(
    app: AppNetworkUsage,
    iconCache: AppIconCache,
    isBlocked: Boolean,
    modifier: Modifier = Modifier,
    isQuotaBlocked: Boolean = false,
    maxUsageBytes: Long = 0L,
    showPackageName: Boolean = true,
    onToggleBlocked: ((Boolean) -> Unit)? = null,
    onToggleQuotaBlocked: ((Boolean) -> Unit)? = null,
) {
    val iconBitmap by produceState(
        initialValue = iconCache.getCached(app.packageName),
        key1 = app.packageName,
    ) {
        if (value == null) {
            value = iconCache.loadIcon(app.packageName)
        }
    }

    val c = ShieldTheme.colors
    var expanded by rememberSaveable(app.packageName) { mutableStateOf(false) }
    val canExpand = onToggleQuotaBlocked != null || showPackageName
    val cardShape = if (expanded) RoundedCornerShape(28.dp) else RoundedCornerShape(24.dp)

    val containerColor = if (isBlocked) c.dangerRowBg else c.bgCard
    val borderStroke = if (isBlocked) {
        BorderStroke(1.dp, c.dangerBorder)
    } else {
        BorderStroke(1.dp, c.borderSubtle)
    }

    val usageFraction = if (maxUsageBytes > 0L && app.totalBytes > 0L) {
        (app.totalBytes.toDouble() / maxUsageBytes.toDouble()).toFloat().coerceIn(0.03f, 1f)
    } else {
        0f
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (canExpand) {
                    Modifier.clip(cardShape).clickable { expanded = !expanded }
                } else {
                    Modifier
                },
            )
            .testTag("app_detail_card_${app.packageName}"),
        shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = borderStroke,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Circular 40.dp app emblem matching HTML renderAppGlyph
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(c.bgElevated)
                        .border(1.dp, c.borderSubtle, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    val bitmap = iconBitmap
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = stringResource(R.string.cd_app_icon, app.appName),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(34.dp).clip(CircleShape),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = stringResource(R.string.cd_app_icon, app.appName),
                            tint = c.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.width(10.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // Row 1: App Name + Allowed/Blocked pill + Total Bytes
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = app.appName,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = c.textMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (isBlocked) c.dangerTint else c.okTint,
                                border = BorderStroke(
                                    1.dp,
                                    if (isBlocked) c.dangerBorder else c.okBorder,
                                ),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (isBlocked) R.string.app_status_blocked else R.string.app_status_allowed,
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = if (isBlocked) c.danger else c.ok,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }

                            if (app.isSystemApp) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = c.bgElevated,
                                    border = BorderStroke(1.dp, c.borderSubtle),
                                ) {
                                    Text(
                                        text = stringResource(R.string.app_badge_system),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = c.textMuted,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Text(
                            text = ByteFormatters.formatBytes(app.totalBytes),
                            style = MetricMediumStyle.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = c.textMain,
                            maxLines = 1,
                        )
                    }

                    // Row 2: Mobile & Wi-Fi telemetry breakdown
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SignalCellularAlt,
                                contentDescription = stringResource(R.string.cd_mobile_data_icon),
                                tint = c.accent,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = ByteFormatters.formatBytes(app.mobile.totalBytes),
                                style = MetricSmallStyle.copy(fontSize = 10.sp),
                                color = c.textMuted,
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Wifi,
                                contentDescription = stringResource(R.string.cd_wifi_data_icon),
                                tint = c.warn,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = ByteFormatters.formatBytes(app.wifi.totalBytes),
                                style = MetricSmallStyle.copy(fontSize = 10.sp),
                                color = c.textMuted,
                            )
                        }

                        if (isQuotaBlocked) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = c.activePillBg,
                            ) {
                                Text(
                                    text = stringResource(R.string.app_badge_quota_armed),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    color = c.accent,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }

                    // Mini Pill Usage Bar (6.dp matching h-1.5)
                    LinearProgressIndicator(
                        progress = { usageFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = if (isBlocked) c.danger else c.accent,
                        trackColor = c.bgElevated,
                        strokeCap = StrokeCap.Round,
                    )
                }

                if (onToggleBlocked != null) {
                    Spacer(modifier = Modifier.width(10.dp))
                    val statusDesc = if (isBlocked) {
                        "${app.appName} ${stringResource(R.string.app_status_blocked)}"
                    } else {
                        "${app.appName} ${stringResource(R.string.app_status_allowed)}"
                    }
                    Switch(
                        checked = isBlocked,
                        onCheckedChange = onToggleBlocked,
                        modifier = Modifier
                            .testTag("app_block_switch_${app.packageName}")
                            .semantics { contentDescription = statusDesc },
                        thumbContent = {
                            Icon(
                                imageVector = if (isBlocked) {
                                    Icons.Rounded.Block
                                } else {
                                    Icons.Rounded.Check
                                },
                                contentDescription = null,
                                modifier = Modifier.size(SwitchDefaults.IconSize),
                            )
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = c.onAccent,
                            checkedTrackColor = c.danger,
                            checkedIconColor = c.danger,
                            uncheckedThumbColor = c.textMuted,
                            uncheckedTrackColor = c.bgElevated,
                            uncheckedBorderColor = c.switchOutline,
                            uncheckedIconColor = c.bgElevated,
                        ),
                    )
                }
            }

            AnimatedVisibility(visible = expanded && canExpand) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 8.dp),
                ) {
                    HorizontalDivider(color = c.dividerInner)
                    Spacer(modifier = Modifier.height(8.dp))

                    if (showPackageName) {
                        Text(
                            text = app.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(bottom = if (onToggleQuotaBlocked != null) 6.dp else 0.dp),
                        )
                    }

                    if (onToggleQuotaBlocked != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.app_quota_block_toggle),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isQuotaBlocked) c.accent else c.textMuted,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = isQuotaBlocked,
                                onCheckedChange = onToggleQuotaBlocked,
                                modifier = Modifier.testTag("app_quota_block_switch_${app.packageName}"),
                            )
                        }
                    }
                }
            }
        }
    }
}
