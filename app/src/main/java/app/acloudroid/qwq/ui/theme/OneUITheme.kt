package app.acloudroid.qwq.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Shared geometry and color tokens for the pure-Compose One UI 8 / 8.5 / 9 design system.
 */
object OneUITokens {
    val CardCornerRadius = 26.dp
    val DialogCornerRadius = 26.dp
    val SmallCardCornerRadius = 20.dp
    val PopupCornerRadius = 26.dp
    val DividerThickness = 0.5.dp
    val DividerInset = 20.dp
    val ScreenPaddingCompact = 20.dp
    val ScreenPaddingWide = 24.dp

    // Light palette: cool alabaster canvas + pure white focus blocks + default dusty rose accent
    val LightCanvas = Color(0xFFF6F6F8)
    val LightCard = Color(0xFFFFFFFF)
    val LightCardHigh = Color(0xFFEFEFF3)
    val LightCardHighest = Color(0xFFE5E5EC)
    val LightOnSurface = Color(0xFF010101)
    val LightOnSurfaceVariant = Color(0xFF636368)
    val LightOutline = Color(0xFFB5B5BD)
    val LightDivider = Color(0xFFE2E2E8)
    val LightPrimary = DefaultLightColorScheme.primary
    val LightOnPrimary = DefaultLightColorScheme.onPrimary
    val LightPrimaryContainer = DefaultLightColorScheme.primaryContainer
    val LightOnPrimaryContainer = DefaultLightColorScheme.onPrimaryContainer
    val LightSecondary = DefaultLightColorScheme.secondary
    val LightOnSecondary = DefaultLightColorScheme.onSecondary
    val LightSecondaryContainer = DefaultLightColorScheme.secondaryContainer
    val LightOnSecondaryContainer = DefaultLightColorScheme.onSecondaryContainer
    val LightError = Color(0xFFD93E36)
    val LightOnError = Color(0xFFFFFFFF)
    val LightErrorContainer = Color(0xFFFCE8E7)
    val LightOnErrorContainer = Color(0xFF8C1D18)

    // Dark palette: signature AMOLED near-black canvas + elevated graphite focus blocks + dusty rose accent
    val DarkCanvas = Color(0xFF010101)
    val DarkCard = Color(0xFF17171A)
    val DarkCardHigh = Color(0xFF252529)
    val DarkCardHighest = Color(0xFF323238)
    val DarkOnSurface = Color(0xFFFAFAFC)
    val DarkOnSurfaceVariant = Color(0xFF9C9CA3)
    val DarkOutline = Color(0xFF56565E)
    val DarkDivider = Color(0xFF2B2B31)
    val DarkPrimary = DefaultDarkColorScheme.primary
    val DarkOnPrimary = DefaultDarkColorScheme.onPrimary
    val DarkPrimaryContainer = DefaultDarkColorScheme.primaryContainer
    val DarkOnPrimaryContainer = DefaultDarkColorScheme.onPrimaryContainer
    val DarkSecondary = DefaultDarkColorScheme.secondary
    val DarkOnSecondary = DefaultDarkColorScheme.onSecondary
    val DarkSecondaryContainer = DefaultDarkColorScheme.secondaryContainer
    val DarkOnSecondaryContainer = DefaultDarkColorScheme.onSecondaryContainer
    val DarkError = Color(0xFFFF5E57)
    val DarkOnError = Color(0xFFFFFFFF)
    val DarkErrorContainer = Color(0xFF3B1312)
    val DarkOnErrorContainer = Color(0xFFFFDAD6)

    // Classic Samsung Blue accents (used when AppColorPalette.CLASSIC_BLUE is selected)
    val ClassicBlueLightPrimary = Color(0xFF0381FE)
    val ClassicBlueLightOnPrimary = Color(0xFFFFFFFF)
    val ClassicBlueLightPrimaryContainer = Color(0xFFDCEEFF)
    val ClassicBlueLightOnPrimaryContainer = Color(0xFF004A99)
    val ClassicBlueLightSecondary = Color(0xFF5A5D66)
    val ClassicBlueLightOnSecondary = Color(0xFFFFFFFF)
    val ClassicBlueLightSecondaryContainer = Color(0xFFEBEBF0)
    val ClassicBlueLightOnSecondaryContainer = Color(0xFF1E1E22)

    val ClassicBlueDarkPrimary = Color(0xFF3E91FF)
    val ClassicBlueDarkOnPrimary = Color(0xFFFFFFFF)
    val ClassicBlueDarkPrimaryContainer = Color(0xFF142D4C)
    val ClassicBlueDarkOnPrimaryContainer = Color(0xFFB8D9FF)
    val ClassicBlueDarkSecondary = Color(0xFFAEAEB6)
    val ClassicBlueDarkOnSecondary = Color(0xFF1A1A1E)
    val ClassicBlueDarkSecondaryContainer = Color(0xFF27272D)
    val ClassicBlueDarkOnSecondaryContainer = Color(0xFFE8E8EE)
}

/**
 * Resolves the accent source passed into [buildOneUIColorScheme] for a static [AppColorPalette].
 * [AppColorPalette.CLASSIC_BLUE] restores the signature Samsung Blue (`#0381FE` / `#3E91FF`),
 * while all other palettes reuse their resolved Material 3 accent tokens.
 */
internal fun resolveOneUIPaletteSource(
    colorPalette: AppColorPalette,
    darkTheme: Boolean,
    customSeedArgb: Int = AppColorPalette.DEFAULT_CUSTOM_SEED_ARGB
): ColorScheme {
    if (colorPalette == AppColorPalette.CLASSIC_BLUE) {
        return if (darkTheme) {
            darkColorScheme(
                primary = OneUITokens.ClassicBlueDarkPrimary,
                onPrimary = OneUITokens.ClassicBlueDarkOnPrimary,
                primaryContainer = OneUITokens.ClassicBlueDarkPrimaryContainer,
                onPrimaryContainer = OneUITokens.ClassicBlueDarkOnPrimaryContainer,
                secondary = OneUITokens.ClassicBlueDarkSecondary,
                onSecondary = OneUITokens.ClassicBlueDarkOnSecondary,
                secondaryContainer = OneUITokens.ClassicBlueDarkSecondaryContainer,
                onSecondaryContainer = OneUITokens.ClassicBlueDarkOnSecondaryContainer
            )
        } else {
            lightColorScheme(
                primary = OneUITokens.ClassicBlueLightPrimary,
                onPrimary = OneUITokens.ClassicBlueLightOnPrimary,
                primaryContainer = OneUITokens.ClassicBlueLightPrimaryContainer,
                onPrimaryContainer = OneUITokens.ClassicBlueLightOnPrimaryContainer,
                secondary = OneUITokens.ClassicBlueLightSecondary,
                onSecondary = OneUITokens.ClassicBlueLightOnSecondary,
                secondaryContainer = OneUITokens.ClassicBlueLightSecondaryContainer,
                onSecondaryContainer = OneUITokens.ClassicBlueLightOnSecondaryContainer
            )
        }
    }
    return colorPalette.resolveColorScheme(darkTheme, customSeedArgb)
}

/**
 * Builds the One UI 8 / 8.5 / 9 [ColorScheme].
 *
 * When [dynamicSource] is supplied (Monet on Android 12+ or a selected [AppColorPalette]),
 * accent roles adopt that palette while the high-contrast One UI canvas/card hierarchy
 * (`#F6F6F8`/`#FFFFFF` in light and `#010101`/`#17171A` in AMOLED dark) and zero `surfaceTint`
 * stay strictly intact.
 */
internal fun buildOneUIColorScheme(
    darkTheme: Boolean,
    dynamicSource: ColorScheme? = null
): ColorScheme {
    return if (darkTheme) {
        darkColorScheme(
            primary = dynamicSource?.primary ?: OneUITokens.DarkPrimary,
            onPrimary = dynamicSource?.onPrimary ?: OneUITokens.DarkOnPrimary,
            primaryContainer = dynamicSource?.primaryContainer ?: OneUITokens.DarkPrimaryContainer,
            onPrimaryContainer = dynamicSource?.onPrimaryContainer ?: OneUITokens.DarkOnPrimaryContainer,
            secondary = dynamicSource?.secondary ?: OneUITokens.DarkSecondary,
            onSecondary = dynamicSource?.onSecondary ?: OneUITokens.DarkOnSecondary,
            secondaryContainer = dynamicSource?.secondaryContainer ?: OneUITokens.DarkSecondaryContainer,
            onSecondaryContainer = dynamicSource?.onSecondaryContainer ?: OneUITokens.DarkOnSecondaryContainer,
            tertiary = dynamicSource?.primary ?: OneUITokens.DarkPrimary,
            onTertiary = dynamicSource?.onPrimary ?: OneUITokens.DarkOnPrimary,
            tertiaryContainer = dynamicSource?.primaryContainer ?: OneUITokens.DarkPrimaryContainer,
            onTertiaryContainer = dynamicSource?.onPrimaryContainer ?: OneUITokens.DarkOnPrimaryContainer,
            background = OneUITokens.DarkCanvas,
            onBackground = OneUITokens.DarkOnSurface,
            surface = OneUITokens.DarkCanvas,
            onSurface = OneUITokens.DarkOnSurface,
            surfaceVariant = OneUITokens.DarkCard,
            onSurfaceVariant = OneUITokens.DarkOnSurfaceVariant,
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = OneUITokens.DarkCanvas,
            surfaceContainerLow = OneUITokens.DarkCard,
            surfaceContainer = OneUITokens.DarkCard,
            surfaceContainerHigh = OneUITokens.DarkCardHigh,
            surfaceContainerHighest = OneUITokens.DarkCardHighest,
            outline = OneUITokens.DarkOutline,
            outlineVariant = OneUITokens.DarkDivider,
            error = OneUITokens.DarkError,
            onError = OneUITokens.DarkOnError,
            errorContainer = OneUITokens.DarkErrorContainer,
            onErrorContainer = OneUITokens.DarkOnErrorContainer
        )
    } else {
        lightColorScheme(
            primary = dynamicSource?.primary ?: OneUITokens.LightPrimary,
            onPrimary = dynamicSource?.onPrimary ?: OneUITokens.LightOnPrimary,
            primaryContainer = dynamicSource?.primaryContainer ?: OneUITokens.LightPrimaryContainer,
            onPrimaryContainer = dynamicSource?.onPrimaryContainer ?: OneUITokens.LightOnPrimaryContainer,
            secondary = dynamicSource?.secondary ?: OneUITokens.LightSecondary,
            onSecondary = dynamicSource?.onSecondary ?: OneUITokens.LightOnSecondary,
            secondaryContainer = dynamicSource?.secondaryContainer ?: OneUITokens.LightSecondaryContainer,
            onSecondaryContainer = dynamicSource?.onSecondaryContainer ?: OneUITokens.LightOnSecondaryContainer,
            tertiary = dynamicSource?.primary ?: OneUITokens.LightPrimary,
            onTertiary = dynamicSource?.onPrimary ?: OneUITokens.LightOnPrimary,
            tertiaryContainer = dynamicSource?.primaryContainer ?: OneUITokens.LightPrimaryContainer,
            onTertiaryContainer = dynamicSource?.onPrimaryContainer ?: OneUITokens.LightOnPrimaryContainer,
            background = OneUITokens.LightCanvas,
            onBackground = OneUITokens.LightOnSurface,
            surface = OneUITokens.LightCanvas,
            onSurface = OneUITokens.LightOnSurface,
            surfaceVariant = OneUITokens.LightCard,
            onSurfaceVariant = OneUITokens.LightOnSurfaceVariant,
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = OneUITokens.LightCanvas,
            surfaceContainerLow = OneUITokens.LightCard,
            surfaceContainer = OneUITokens.LightCard,
            surfaceContainerHigh = OneUITokens.LightCardHigh,
            surfaceContainerHighest = OneUITokens.LightCardHighest,
            outline = OneUITokens.LightOutline,
            outlineVariant = OneUITokens.LightDivider,
            error = OneUITokens.LightError,
            onError = OneUITokens.LightOnError,
            errorContainer = OneUITokens.LightErrorContainer,
            onErrorContainer = OneUITokens.LightOnErrorContainer
        )
    }
}

@Composable
fun OneUIThemeRoot(
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    colorPalette: AppColorPalette = AppColorPalette.ROSE_PINK,
    customSeedArgb: Int = AppColorPalette.DEFAULT_CUSTOM_SEED_ARGB,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    LaunchedEffect(darkTheme) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
    }

    val accentSource = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        resolveOneUIPaletteSource(colorPalette, darkTheme, customSeedArgb)
    }

    val colorScheme = buildOneUIColorScheme(
        darkTheme = darkTheme,
        dynamicSource = accentSource
    )

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
