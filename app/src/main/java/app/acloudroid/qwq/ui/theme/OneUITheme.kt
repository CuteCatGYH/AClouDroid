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

    // Light palette: cool alabaster canvas + pure white focus blocks + Samsung Blue
    val LightCanvas = Color(0xFFF6F6F8)
    val LightCard = Color(0xFFFFFFFF)
    val LightCardHigh = Color(0xFFEFEFF3)
    val LightCardHighest = Color(0xFFE5E5EC)
    val LightOnSurface = Color(0xFF010101)
    val LightOnSurfaceVariant = Color(0xFF636368)
    val LightOutline = Color(0xFFB5B5BD)
    val LightDivider = Color(0xFFE2E2E8)
    val LightPrimary = Color(0xFF0381FE)
    val LightOnPrimary = Color(0xFFFFFFFF)
    val LightPrimaryContainer = Color(0xFFDCEEFF)
    val LightOnPrimaryContainer = Color(0xFF004A99)
    val LightSecondary = Color(0xFF5A5D66)
    val LightOnSecondary = Color(0xFFFFFFFF)
    val LightSecondaryContainer = Color(0xFFEBEBF0)
    val LightOnSecondaryContainer = Color(0xFF1E1E22)
    val LightError = Color(0xFFD93E36)
    val LightOnError = Color(0xFFFFFFFF)
    val LightErrorContainer = Color(0xFFFCE8E7)
    val LightOnErrorContainer = Color(0xFF8C1D18)

    // Dark palette: signature AMOLED near-black canvas + elevated graphite focus blocks
    val DarkCanvas = Color(0xFF010101)
    val DarkCard = Color(0xFF17171A)
    val DarkCardHigh = Color(0xFF252529)
    val DarkCardHighest = Color(0xFF323238)
    val DarkOnSurface = Color(0xFFFAFAFC)
    val DarkOnSurfaceVariant = Color(0xFF9C9CA3)
    val DarkOutline = Color(0xFF56565E)
    val DarkDivider = Color(0xFF2B2B31)
    val DarkPrimary = Color(0xFF3E91FF)
    val DarkOnPrimary = Color(0xFFFFFFFF)
    val DarkPrimaryContainer = Color(0xFF142D4C)
    val DarkOnPrimaryContainer = Color(0xFFB8D9FF)
    val DarkSecondary = Color(0xFFAEAEB6)
    val DarkOnSecondary = Color(0xFF1A1A1E)
    val DarkSecondaryContainer = Color(0xFF27272D)
    val DarkOnSecondaryContainer = Color(0xFFE8E8EE)
    val DarkError = Color(0xFFFF5E57)
    val DarkOnError = Color(0xFFFFFFFF)
    val DarkErrorContainer = Color(0xFF3B1312)
    val DarkOnErrorContainer = Color(0xFFFFDAD6)
}

/**
 * Builds the One UI 8 / 8.5 / 9 [ColorScheme].
 *
 * When [dynamicSource] is supplied (Monet on Android 12+), accent roles adopt the user's wallpaper
 * palette while the high-contrast One UI canvas/card hierarchy (`#F6F6F8`/`#FFFFFF` in light and
 * `#010101`/`#17171A` in AMOLED dark) and zero `surfaceTint` stay strictly intact.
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

    val dynamicSource = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        null
    }

    val colorScheme = buildOneUIColorScheme(
        darkTheme = darkTheme,
        dynamicSource = dynamicSource
    )

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
