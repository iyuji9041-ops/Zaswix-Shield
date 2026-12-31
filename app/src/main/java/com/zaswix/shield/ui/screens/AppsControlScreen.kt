package com.zaswix.shield.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zaswix.shield.R
import com.zaswix.shield.data.stats.AppIconCache
import com.zaswix.shield.ui.AppFilterMode
import com.zaswix.shield.ui.NetGuardUiState
import com.zaswix.shield.ui.components.AppDetailCard
import com.zaswix.shield.ui.theme.ShieldTheme

/**
 * Searchable per-application network control screen matching the prototype HTML Apps Manager:
 * floating 44.dp search pill, All / Allowed / Blocked filter pills (peach active chip),
 * secondary System / Sort / Clear chips, and full-capsule [AppDetailCard] list.
 */
@Composable
fun AppsControlScreen(
    uiState: NetGuardUiState,
    iconCache: AppIconCache,
    onSearchQueryChange: (String) -> Unit,
    onSelectFilterMode: (AppFilterMode) -> Unit,
    onToggleShowSystemApps: () -> Unit,
    onToggleSortByUsage: () -> Unit,
    onToggleAppBlocked: (String) -> Unit,
    onToggleAppQuotaBlocked: (String) -> Unit,
    onClearAllBlocked: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onNavigateBack)
    val c = ShieldTheme.colors

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Floating 44.dp Search Pill Input matching HTML
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(50))
                        .background(c.bgCard)
                        .border(1.dp, c.borderSubtle, RoundedCornerShape(50))
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = c.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (uiState.searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.apps_search_placeholder),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                                color = c.textMuted,
                            )
                        }
                        BasicTextField(
                            value = uiState.searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                            ),
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 12.5.sp,
                                color = c.textMain,
                            ),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("apps_search_field"),
                        )
                    }
                    if (uiState.searchQuery.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable { onSearchQueryChange("") }
                                .testTag("clear_search_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(c.bgElevated),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_clear_search),
                                    tint = c.textMuted,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }

                // Filter Pills: All (N) | Allowed | Blocked + X Blocked
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PrototypeFilterPill(
                            label = stringResource(R.string.filter_all_count, uiState.totalVisibleAppsCount),
                            selected = uiState.appFilterMode == AppFilterMode.ALL,
                            onClick = { onSelectFilterMode(AppFilterMode.ALL) },
                            modifier = Modifier.testTag("filter_mode_all_chip"),
                        )
                        PrototypeFilterPill(
                            label = stringResource(R.string.filter_allowed),
                            selected = uiState.appFilterMode == AppFilterMode.ALLOWED,
                            onClick = { onSelectFilterMode(AppFilterMode.ALLOWED) },
                            modifier = Modifier.testTag("filter_mode_allowed_chip"),
                        )
                        PrototypeFilterPill(
                            label = stringResource(R.string.filter_blocked),
                            selected = uiState.appFilterMode == AppFilterMode.BLOCKED,
                            onClick = { onSelectFilterMode(AppFilterMode.BLOCKED) },
                            modifier = Modifier.testTag("filter_blocked_only_chip"),
                        )
                    }

                    Text(
                        text = stringResource(R.string.apps_blocked_count_badge, uiState.blockedPackages.size),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = c.textMuted,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }

                // Secondary utility bar (System apps, Sort, Clear All)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    UtilityChipPill(
                        label = stringResource(R.string.filter_system_apps),
                        icon = Icons.Rounded.Memory,
                        selected = uiState.showSystemApps,
                        onClick = onToggleShowSystemApps,
                        modifier = Modifier.testTag("filter_system_apps_chip"),
                    )
                    UtilityChipPill(
                        label = stringResource(
                            if (uiState.sortByUsage) R.string.filter_sort_usage else R.string.filter_sort_name,
                        ),
                        icon = Icons.Rounded.SwapVert,
                        selected = true,
                        onClick = onToggleSortByUsage,
                        modifier = Modifier.testTag("filter_sort_chip"),
                    )

                    if (uiState.blockedPackages.isNotEmpty()) {
                        TextButton(
                            onClick = onClearAllBlocked,
                            modifier = Modifier.testTag("clear_all_blocked_button"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Block,
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.size(4.dp))
                            Text(
                                text = stringResource(R.string.apps_block_all_clear),
                                color = c.accent,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }
                }
            }

            if (uiState.filteredApps.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 20.dp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        colors = CardDefaults.outlinedCardColors(containerColor = c.bgCard),
                        border = BorderStroke(1.dp, c.borderSubtle),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FilterList,
                                contentDescription = null,
                                tint = c.textMuted,
                                modifier = Modifier.size(28.dp),
                            )
                            Text(
                                text = stringResource(R.string.apps_empty_title),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = c.textMain,
                            )
                            Text(
                                text = stringResource(R.string.apps_empty_body),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                                color = c.textMuted,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("apps_control_list"),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 2.dp,
                        bottom = 104.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(
                        items = uiState.filteredApps,
                        key = { it.packageName },
                        contentType = { "app_detail_card" },
                    ) { app ->
                        AppDetailCard(
                            app = app,
                            iconCache = iconCache,
                            isBlocked = app.packageName in uiState.blockedPackages,
                            isQuotaBlocked = app.packageName in uiState.quotaBlockPackages,
                            maxUsageBytes = uiState.maxAppUsageBytes,
                            showPackageName = true,
                            onToggleBlocked = { onToggleAppBlocked(app.packageName) },
                            onToggleQuotaBlocked = { onToggleAppQuotaBlocked(app.packageName) },
                        )
                    }

                    item(key = "apps_bottom_spacer") {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun PrototypeFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ShieldTheme.colors
    Surface(
        modifier = modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) c.accent else c.bgCard,
        border = if (selected) null else BorderStroke(1.dp, c.borderSubtle),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) c.onAccent else c.textMuted,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun UtilityChipPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = ShieldTheme.colors
    Surface(
        modifier = modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) c.activePillBg else c.bgCard,
        border = BorderStroke(
            1.dp,
            if (selected) c.activePillBorder else c.borderSubtle,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) c.accent else c.textMuted,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                ),
                color = if (selected) c.accent else c.textMuted,
            )
        }
    }
}
