package com.zaswix.shield.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext

val LocalShieldColors = staticCompositionLocalOf<ShieldColors> { WarmEspressoTheme.colors }

object ShieldTheme {
    val colors: ShieldColors
        @Composable
        @ReadOnlyComposable
        get() = LocalShieldColors.current
}

private fun ShieldColors.toMaterialColorScheme(): ColorScheme {
    val solidCard = bgCard.compositeOver(bgApp)
    val solidElevated = bgElevated.compositeOver(bgApp)
    val okContainer = okTint.compositeOver(solidCard)
    val dangerContainer = dangerTint.compositeOver(solidCard)
    val highestSurface = activePillBg.compositeOver(solidElevated)
    return if (isDark) {
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = activePillBg,
            onPrimaryContainer = accent,
            secondary = subtextPill,
            onSecondary = onAccent,
            secondaryContainer = solidElevated,
            onSecondaryContainer = textMain,
            tertiary = ok,
            onTertiary = onOk,
            tertiaryContainer = okContainer,
            onTertiaryContainer = ok,
            error = danger,
            onError = androidx.compose.ui.graphics.Color(0xFF1F0A0A),
            errorContainer = dangerContainer,
            onErrorContainer = danger,
            background = bgApp,
            onBackground = textMain,
            surface = bgApp,
            onSurface = textMain,
            surfaceVariant = solidElevated,
            onSurfaceVariant = textMuted,
            outline = switchOutline,
            outlineVariant = borderSubtle,
            surfaceContainerLowest = bgApp,
            surfaceContainerLow = bgModal,
            surfaceContainer = solidCard,
            surfaceContainerHigh = solidElevated,
            surfaceContainerHighest = highestSurface,
        )
    } else {
        lightColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = activePillBg,
            onPrimaryContainer = accent,
            secondary = subtextPill,
            onSecondary = onAccent,
            secondaryContainer = solidElevated,
            onSecondaryContainer = textMain,
            tertiary = ok,
            onTertiary = onOk,
            tertiaryContainer = okContainer,
            onTertiaryContainer = ok,
            error = danger,
            onError = androidx.compose.ui.graphics.Color.White,
            errorContainer = dangerContainer,
            onErrorContainer = danger,
            background = bgApp,
            onBackground = textMain,
            surface = bgApp,
            onSurface = textMain,
            surfaceVariant = solidElevated,
            onSurfaceVariant = textMuted,
            outline = switchOutline,
            outlineVariant = borderSubtle,
            surfaceContainerLowest = bgApp,
            surfaceContainerLow = bgModal,
            surfaceContainer = solidCard,
            surfaceContainerHigh = solidElevated,
            surfaceContainerHighest = highestSurface,
        )
    }
}

/**
 * Material 3 + custom Zaswix Shield token theme supporting all 12 built-in non-neon themes.
 */
@Composable
fun NetGuardTheme(
    themeId: String = WarmEspressoTheme.id,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val preset = findShieldTheme(themeId)
    val shieldColors = preset.colors
    val colorScheme = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        if (shieldColors.isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        shieldColors.toMaterialColorScheme()
    }

    CompositionLocalProvider(LocalShieldColors provides shieldColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}
