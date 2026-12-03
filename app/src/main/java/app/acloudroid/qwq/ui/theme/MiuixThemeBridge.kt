package app.acloudroid.qwq.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor as MaterialLocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowInsetsControllerCompat
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors as MiuixColors
import top.yukonga.miuix.kmp.theme.LocalContentColor as MiuixLocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * Root theme wrapper for [UiStyle.MIUIX].
 *
 * Wraps the content with [MiuixTheme] and mirrors its resolved palette into an inner
 * [MaterialTheme] bridge so shared components that still read `MaterialTheme.colorScheme`
 * (such as `MarkdownText`, `PhotoGridItem`, `MonthHeader`, and `PhotoInfoCard`) automatically
 * follow Miuix light/dark/Monet tokens.
 *
 * IMPORTANT: `MiuixTheme` mutates a single `Colors` object in-place via `updateColorsFrom(...)`
 * when `ThemeController.colorSchemeMode` changes (e.g. toggling Monet off). Therefore we MUST
 * NOT key `remember(...)` on the `Colors` object reference itself — we read its SnapshotState
 * properties directly so every bridged token updates immediately on the next frame.
 */
@Composable
fun MiuixThemeRoot(
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val useMonet = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val schemeMode = when (themeMode) {
        ThemeMode.SYSTEM -> if (useMonet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
        ThemeMode.LIGHT -> if (useMonet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        ThemeMode.DARK -> if (useMonet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
    }

    val controller = remember(schemeMode, darkTheme) {
        ThemeController(
            colorSchemeMode = schemeMode,
            isDark = darkTheme
        )
    }

    val context = LocalContext.current
    LaunchedEffect(darkTheme) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MiuixTheme(controller = controller) {
        val mc = MiuixTheme.colorScheme
        // Reading snapshot properties directly guarantees instant recomposition when Monet or
        // dark mode is toggled without requiring a full UI style switch.
        val bridgedMaterialColors = miuixToMaterialColorScheme(mc, darkTheme, useMonet)

        CompositionLocalProvider(
            MiuixLocalContentColor provides mc.onSurface,
            MaterialLocalContentColor provides mc.onSurface
        ) {
            MaterialTheme(
                colorScheme = bridgedMaterialColors,
                content = content
            )
        }
    }
}

/**
 * Maps Miuix color tokens to Material 3 roles.
 *
 * In Miuix:
 *  - `surface` is the page canvas (`#F7F7F7` light / `#000000` dark)
 *  - `surfaceContainer` is the elevated card container (`#FFFFFF` light / `#242424` dark)
 *  - Under static HyperOS (non-Monet), `primaryContainer` is solid `#3482FF` while
 *    `tertiaryContainer` is the soft pastel blue container (`#EAF2FF` / `#2B3B54`).
 *  - Under Monet (`useMonet = true`), `primaryContainer` is the soft primary-hue container
 *    (matching Material 3 `primaryContainer`), whereas `tertiaryContainer` is Android's +60°
 *    complementary `accent3` (often harsh bright yellow on warm wallpapers). Therefore we
 *    route `primaryContainer` to `mc.primaryContainer` when Monet is active and
 *    `mc.tertiaryContainer` only for the static HyperOS palette.
 */
internal fun miuixToMaterialColorScheme(
    mc: MiuixColors,
    darkTheme: Boolean,
    useMonet: Boolean = false
): ColorScheme {
    // Under static HyperOS (non-Monet), `tertiaryContainer` is the soft pastel blue (`#EAF2FF`).
    // Under Monet (`Spec2025`), `tertiaryContainer` is +60° rotated accent3 (harsh yellow on warm
    // wallpapers) and `primaryContainer` is a high-chroma mid-tone, while `secondaryContainer`
    // provides the gentle pastel accent tint matching Material 3's primaryContainer/secondaryContainer.
    val softPrimaryContainer = if (useMonet) mc.secondaryContainer else mc.tertiaryContainer
    val softOnPrimaryContainer = if (useMonet) mc.onSecondaryContainer else mc.onTertiaryContainer
    return if (darkTheme) {
        darkColorScheme(
            primary = mc.primary,
            onPrimary = mc.onPrimary,
            primaryContainer = softPrimaryContainer,
            onPrimaryContainer = softOnPrimaryContainer,
            secondary = mc.secondaryVariant,
            onSecondary = mc.onSecondaryVariant,
            secondaryContainer = mc.secondaryContainer,
            onSecondaryContainer = if (useMonet) mc.onSecondaryContainer else mc.onSurfaceSecondary,
            tertiary = mc.primary,
            onTertiary = mc.onPrimary,
            tertiaryContainer = mc.tertiaryContainer,
            onTertiaryContainer = mc.onTertiaryContainer,
            background = mc.surface,
            onBackground = mc.onSurface,
            surface = mc.surface,
            onSurface = mc.onSurface,
            surfaceVariant = mc.surfaceContainer,
            onSurfaceVariant = mc.onSurfaceVariantSummary,
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = mc.surface,
            surfaceContainerLow = mc.surfaceContainer,
            surfaceContainer = mc.surfaceContainer,
            surfaceContainerHigh = mc.surfaceContainerHighest,
            surfaceContainerHighest = mc.surfaceContainerHighest,
            outline = mc.outline,
            outlineVariant = mc.dividerLine,
            error = mc.error,
            onError = mc.onError,
            errorContainer = mc.errorContainer,
            onErrorContainer = mc.onErrorContainer
        )
    } else {
        lightColorScheme(
            primary = mc.primary,
            onPrimary = mc.onPrimary,
            primaryContainer = softPrimaryContainer,
            onPrimaryContainer = softOnPrimaryContainer,
            secondary = mc.secondaryVariant,
            onSecondary = mc.onSecondaryVariant,
            secondaryContainer = mc.secondaryContainer,
            onSecondaryContainer = if (useMonet) mc.onSecondaryContainer else mc.onSurfaceSecondary,
            tertiary = mc.primary,
            onTertiary = mc.onPrimary,
            tertiaryContainer = mc.tertiaryContainer,
            onTertiaryContainer = mc.onTertiaryContainer,
            background = mc.surface,
            onBackground = mc.onSurface,
            surface = mc.surface,
            onSurface = mc.onSurface,
            surfaceVariant = mc.surfaceContainer,
            onSurfaceVariant = mc.onSurfaceVariantSummary,
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = mc.surface,
            surfaceContainerLow = mc.surfaceContainer,
            surfaceContainer = mc.surfaceContainer,
            surfaceContainerHigh = mc.surfaceContainer,
            surfaceContainerHighest = mc.surfaceContainerHigh,
            outline = mc.outline,
            outlineVariant = mc.dividerLine,
            error = mc.error,
            onError = mc.onError,
            errorContainer = mc.errorContainer,
            onErrorContainer = mc.onErrorContainer
        )
    }
}
