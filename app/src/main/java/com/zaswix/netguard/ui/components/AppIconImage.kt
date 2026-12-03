package com.zaswix.netguard.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.zaswix.netguard.data.stats.AppIconCache
import com.zaswix.netguard.data.stats.ByteFormatters

/**
 * Renders an installed app's icon via the bounded LRU [AppIconCache] without blocking composition.
 */
@Composable
fun CachedAppIcon(
    packageName: String,
    appName: String,
    iconCache: AppIconCache,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    var bitmap by remember(packageName) { mutableStateOf(iconCache.getCached(packageName)) }

    LaunchedEffect(packageName) {
        if (bitmap == null) {
            bitmap = iconCache.loadIcon(packageName)
        }
    }

    val shape = RoundedCornerShape(10.dp)
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = stringResource(R.string.cd_app_icon, appName),
            modifier = modifier
                .size(size)
                .clip(shape),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Apps,
                contentDescription = stringResource(R.string.cd_app_icon, appName),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(size * 0.55f),
            )
        }
    }
}

/**
 * Material 3 dialog for configuring the daily Mobile Data quota threshold in megabytes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuotaLimitDialog(
    currentLimitMb: Long,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit,
) {
    var textValue by remember(currentLimitMb) { mutableStateOf(currentLimitMb.toString()) }
    val parsedValue = textValue.toLongOrNull()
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
                    value = textValue,
                    onValueChange = { input ->
                        textValue = input.filter { it.isDigit() }.take(6)
                    },
                    label = { Text(stringResource(R.string.quota_dialog_hint)) },
                    singleLine = true,
                    isError = !isValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    suffix = { Text("MB") },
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
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    presets.forEach { presetMb ->
                        AssistChip(
                            onClick = { textValue = presetMb.toString() },
                            label = { Text(ByteFormatters.formatMb(presetMb)) },
                            modifier = Modifier.testTag("quota_preset_$presetMb"),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (parsedValue != null) {
                        onSave(parsedValue)
                    }
                },
                enabled = isValid,
                modifier = Modifier.testTag("quota_save_button"),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("quota_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
