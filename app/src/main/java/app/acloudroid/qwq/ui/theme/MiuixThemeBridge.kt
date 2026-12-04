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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowInsetsControllerCompat
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.Colors as MiuixColors
import top.yukonga.miuix.kmp.theme.LocalContentColor as MiuixLocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * Builds fresh static Miuix [MiuixColors] mapped from the given [AppColorPalette], mirroring
 * Miuix's own Monet MD3-to-Miuix mapping so every preset palette works consistently across
 * Material 3, One UI, and Miuix.
 *
 * Always allocates a new instance because `MiuixTheme` mutates `Colors` in-place via
 * `updateColorsFrom(...)`.
 */
internal fun buildDefaultMiuixColors(
    darkTheme: Boolean,
    colorPalette: AppColorPalette = AppColorPalette.ROSE_PINK,
    customSeedArgb: Int = AppColorPalette.DEFAULT_CUSTOM_SEED_ARGB
): MiuixColors {
    val s = colorPalette.resolveColorScheme(darkTheme, customSeedArgb)
    val baseSurface = s.surface
    val baseContainerHigh = s.surfaceContainerHigh
    val onSurfaceSecondary = s.onSurface.copy(alpha = 0.8f).compositeOver(baseSurface)
    val onSurfaceContainerHigh = s.onSurface.copy(alpha = 0.8f).compositeOver(baseContainerHigh)
    val sliderBackground = s.primary.copy(alpha = 0.2f).compositeOver(baseSurface)
    val disabledPrimary = s.primary.copy(alpha = 0.38f).compositeOver(baseSurface)
    val disabledOnPrimary = s.onPrimary.copy(alpha = 0.38f).compositeOver(disabledPrimary)
    val disabledPrimaryButton = s.primary.copy(alpha = 0.38f).compositeOver(baseSurface)
    val disabledOnPrimaryButton = s.onPrimary.copy(alpha = 0.6f).compositeOver(disabledPrimaryButton)
    val disabledPrimarySlider = s.primary.copy(alpha = 0.38f).compositeOver(baseSurface)
    val disabledSecondary = s.outlineVariant.copy(alpha = 0.5f).compositeOver(baseSurface)
    val disabledOnSecondary = s.onSurface.copy(alpha = 0.38f).compositeOver(disabledSecondary)
    val disabledSecondaryVariant = s.surfaceContainerHigh.copy(alpha = 0.6f).compositeOver(baseSurface)
    val disabledOnSecondaryVariant = s.onSurface.copy(alpha = 0.38f).compositeOver(disabledSecondaryVariant)

    return MiuixColors(
        primary = s.primary,
        onPrimary = s.onPrimary,
        primaryVariant = s.primaryFixed,
        onPrimaryVariant = s.onPrimaryFixed,
        error = s.error,
        onError = s.onError,
        errorContainer = s.errorContainer,
        onErrorContainer = s.onErrorContainer,
        disabledPrimary = disabledPrimary,
        disabledOnPrimary = disabledOnPrimary,
        disabledPrimaryButton = disabledPrimaryButton,
        disabledOnPrimaryButton = disabledOnPrimaryButton,
        disabledPrimarySlider = disabledPrimarySlider,
        primaryContainer = s.primaryContainer,
        onPrimaryContainer = s.onPrimaryContainer,
        secondary = s.outlineVariant,
        onSecondary = s.outline,
        secondaryVariant = s.surfaceContainerHigh,
        onSecondaryVariant = s.onSurface,
        disabledSecondary = disabledSecondary,
        disabledOnSecondary = disabledOnSecondary,
        disabledSecondaryVariant = disabledSecondaryVariant,
        disabledOnSecondaryVariant = disabledOnSecondaryVariant,
        secondaryContainer = s.secondaryContainer,
        onSecondaryContainer = s.onSecondaryContainer,
        secondaryContainerVariant = s.surfaceContainerHighest,
        onSecondaryContainerVariant = s.onSurfaceVariant,
        tertiaryContainer = s.tertiaryContainer,
        onTertiaryContainer = s.onTertiaryContainer,
        tertiaryContainerVariant = s.onTertiaryContainer,
        background = s.background,
        onBackground = s.onBackground,
        onBackgroundVariant = s.primary,
        surface = s.surface,
        onSurface = s.onSurface,
        surfaceVariant = s.surfaceVariant,
        onSurfaceSecondary = onSurfaceSecondary,
        onSurfaceVariantSummary = s.onSurfaceVariant,
        onSurfaceVariantActions = s.onSurfaceVariant,
        disabledOnSurface = s.onSurface,
        surfaceContainer = s.surfaceContainer,
        onSurfaceContainer = s.onSurface,
        onSurfaceContainerVariant = s.onSurfaceVariant,
        surfaceContainerHigh = s.surfaceContainerHigh,
        onSurfaceContainerHigh = onSurfaceContainerHigh,
        surfaceContainerHighest = s.surfaceContainerHighest,
        onSurfaceContainerHighest = s.onSurface,
        outline = s.outline,
        dividerLine = s.outlineVariant,
        windowDimming = if (darkTheme) Color.Black.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.3f),
        sliderKeyPoint = s.primary,
        sliderKeyPointForeground = s.surfaceContainerHigh,
        sliderBackground = sliderBackground
    )
}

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
    colorPalette: AppColorPalette = AppColorPalette.ROSE_PINK,
    customSeedArgb: Int = AppColorPalette.DEFAULT_CUSTOM_SEED_ARGB,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val useMonet = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val useNativeHyperOsBlue = !useMonet && colorPalette == AppColorPalette.CLASSIC_BLUE
    val schemeMode = when (themeMode) {
        ThemeMode.SYSTEM -> if (useMonet) ColorSchemeMode.MonetSystem else ColorSchemeMode.System
        ThemeMode.LIGHT -> if (useMonet) ColorSchemeMode.MonetLight else ColorSchemeMode.Light
        ThemeMode.DARK -> if (useMonet) ColorSchemeMode.MonetDark else ColorSchemeMode.Dark
    }

    val controller = remember(schemeMode, darkTheme, colorPalette, customSeedArgb) {
        if (useNativeHyperOsBlue) {
            ThemeController(
                colorSchemeMode = schemeMode,
                isDark = darkTheme
            )
        } else {
            ThemeController(
                colorSchemeMode = schemeMode,
                lightColors = buildDefaultMiuixColors(
                    darkTheme = false,
                    colorPalette = colorPalette,
                    customSeedArgb = customSeedArgb
                ),
                darkColors = buildDefaultMiuixColors(
                    darkTheme = true,
                    colorPalette = colorPalette,
                    customSeedArgb = customSeedArgb
                ),
                isDark = darkTheme
            )
        }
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
        // Reading snapshot properties directly guarantees instant recomposition when Monet,
        // palette selection, or dark mode is toggled without requiring a full UI style switch.
        val bridgedMaterialColors = miuixToMaterialColorScheme(
            mc = mc,
            darkTheme = darkTheme,
            useNativeHyperOsStatic = useNativeHyperOsBlue
        )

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
 *  - `surface` is the page canvas
 *  - `surfaceContainer` is the elevated card container
 *  - Under native HyperOS static blue ([useNativeHyperOsStatic] = true), `tertiaryContainer` is
 *    the soft pastel blue container (`#EAF2FF` / `#2B3B54`).
 *  - Under Monet or any MD3-mapped preset palette, `tertiaryContainer` is Android's +60°
 *    complementary `accent3`, while `secondaryContainer` provides the gentle primary-tinted
 *    container matching Material 3's soft container roles.
 */
internal fun miuixToMaterialColorScheme(
    mc: MiuixColors,
    darkTheme: Boolean,
    useNativeHyperOsStatic: Boolean = false
): ColorScheme {
    val softPrimaryContainer = if (useNativeHyperOsStatic) mc.tertiaryContainer else mc.secondaryContainer
    val softOnPrimaryContainer = if (useNativeHyperOsStatic) mc.onTertiaryContainer else mc.onSecondaryContainer
    val resolvedOnSecondaryContainer = if (useNativeHyperOsStatic) mc.onSurfaceSecondary else mc.onSecondaryContainer
    return if (darkTheme) {
        darkColorScheme(
            primary = mc.primary,
            onPrimary = mc.onPrimary,
            primaryContainer = softPrimaryContainer,
            onPrimaryContainer = softOnPrimaryContainer,
            secondary = mc.secondaryVariant,
            onSecondary = mc.onSecondaryVariant,
            secondaryContainer = mc.secondaryContainer,
            onSecondaryContainer = resolvedOnSecondaryContainer,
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
            onSecondaryContainer = resolvedOnSecondaryContainer,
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
