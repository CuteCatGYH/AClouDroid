package app.acloudroid.qwq.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Classic Material Design 1 (Android 5.0–7.1 Lollipop / Marshmallow / Nougat) geometry and palette tokens.
 *
 * Authentic 2014–2016 visual traits:
 *  - Bold, saturated 500/700 `colorPrimary` / `colorPrimaryDark` paired with a contrasting vivid A200/A400 `colorAccent`
 *    (zero Monet/Material You dynamic desaturation — pre-Android-12 vivid Material 19-color swatches)
 *  - Distinct Google-suite per-module brand colors (Blue Photos, Teal Backup, Indigo Drive, Amber/Orange Keep Notes,
 *    Deep Purple Reminders, Green Find, and Stock Android 5–7 Blue Grey + Teal Settings)
 *  - `#EEEEEE` (Grey 200) light canvas with `#FFFFFF` elevated 2dp paper cards and key-light drop shadows
 *  - `#303030` dark canvas with `#424242` paper cards and deep 800/900 colored bars + luminous A200 accents
 */
object Material1Tokens {
    val CardCornerRadius = 2.dp
    val ButtonCornerRadius = 2.dp
    val DialogCornerRadius = 2.dp
    val PopupCornerRadius = 2.dp
    val SheetCornerRadius = 0.dp

    val CardElevation = 2.dp
    val AppBarElevation = 4.dp
    val FabElevation = 6.dp
    val FabPressedElevation = 12.dp
    val NavBarElevation = 8.dp
    val MenuElevation = 8.dp
    val DialogElevation = 24.dp
    val DividerThickness = 1.dp

    // Light palette: Grey 200 (#EEEEEE) canvas so pure #FFFFFF 2dp paper cards pop with tactile depth
    val LightCanvas = Color(0xFFEEEEEE)
    val LightPaper = Color(0xFFFFFFFF)
    val LightSurfaceHigh = Color(0xFFE0E0E0)
    val LightSurfaceHighest = Color(0xFFD6D6D6)
    val LightOnSurface = Color(0xDE000000)        // 87% black (official M1 primary ink)
    val LightOnSurfaceVariant = Color(0x8A000000) // 54% black (official M1 secondary ink)
    val LightOutline = Color(0xFFBDBDBD)
    val LightDivider = Color(0x1F000000)          // 12% black (official M1 divider)
    val LightError = Color(0xFFD32F2F)
    val LightErrorContainer = Color(0xFFFFCDD2)
    val LightOnErrorContainer = Color(0xFFB71C1C)

    // Dark palette: Theme.Material (#303030 canvas, #424242 cards, #212121 chrome)
    val DarkCanvas = Color(0xFF303030)
    val DarkPaper = Color(0xFF424242)
    val DarkBar = Color(0xFF212121)
    val DarkStatusBar = Color(0xFF000000)
    val DarkSurfaceHigh = Color(0xFF4F4F4F)
    val DarkSurfaceHighest = Color(0xFF616161)
    val DarkOnSurface = Color(0xFFFFFFFF)         // 100% white
    val DarkOnSurfaceVariant = Color(0xB3FFFFFF)  // 70% white (official M1 dark secondary ink)
    val DarkOutline = Color(0xFF757575)
    val DarkDivider = Color(0x1FFFFFFF)           // 12% white
    val DarkError = Color(0xFFEF5350)
    val DarkErrorContainer = Color(0xFF5D1F1F)
    val DarkOnErrorContainer = Color(0xFFFFCDD2)

    // Iconic Android 5.0 Lollipop Indigo 500 / 700 + Pink A200 default
    val ClassicIndigo500 = Color(0xFF3F51B5)
    val ClassicIndigo700 = Color(0xFF303F9F)
    val ClassicIndigo800 = Color(0xFF283593)
    val ClassicIndigo900 = Color(0xFF1A237E)
    val ClassicIndigoA100 = Color(0xFF8C9EFF)
    val ClassicPinkA200 = Color(0xFFFF4081)
}

/**
 * Per-module Material Design 1 (2014–2016) signature swatch pairings.
 * Each module pairs an authentic Material 500/700 primary with a contrasting vivid A200/A400 accent.
 */
enum class Material1Module {
    DEFAULT,
    PHOTOS,
    ALBUMS,
    DRIVE,
    NOTES,
    REMINDERS,
    FIND_MY,
    SETTINGS
}

@Immutable
internal data class Material1Swatch(
    // Light mode: classic 500 ActionBar + 700 StatusBar + vivid contrasting A200/A400 Accent
    val barLight: Color,
    val statusLight: Color,
    val primaryLight: Color,
    val accentLight: Color,
    val primaryContainerLight: Color,
    val onPrimaryContainerLight: Color,
    // Dark mode: rich 800 ActionBar + 900 StatusBar + bright A200/300 tint + vivid Accent
    val barDark: Color,
    val statusDark: Color,
    val primaryDark: Color,
    val accentDark: Color,
    val primaryContainerDark: Color,
    val onPrimaryContainerDark: Color
)

internal fun material1SwatchFor(module: Material1Module): Material1Swatch = when (module) {
    // Google Photos 2015: Blue 500 / 700 + Pink A200 FAB & controls
    Material1Module.PHOTOS -> Material1Swatch(
        barLight = Color(0xFF2196F3),
        statusLight = Color(0xFF1976D2),
        primaryLight = Color(0xFF2196F3),
        accentLight = Color(0xFFFF4081),
        primaryContainerLight = Color(0xFFBBDEFB),
        onPrimaryContainerLight = Color(0xFF0D47A1),
        barDark = Color(0xFF1565C0),
        statusDark = Color(0xFF0D47A1),
        primaryDark = Color(0xFF40C4FF),
        accentDark = Color(0xFFFF4081),
        primaryContainerDark = Color(0xFF0D47A1),
        onPrimaryContainerDark = Color(0xFFBBDEFB)
    )

    // Local Backup: Material Teal 500 / 700 + Deep Orange A200 switches & accents
    Material1Module.ALBUMS -> Material1Swatch(
        barLight = Color(0xFF009688),
        statusLight = Color(0xFF00796B),
        primaryLight = Color(0xFF009688),
        accentLight = Color(0xFFFF6E40),
        primaryContainerLight = Color(0xFFB2DFDB),
        onPrimaryContainerLight = Color(0xFF004D40),
        barDark = Color(0xFF00695C),
        statusDark = Color(0xFF004D40),
        primaryDark = Color(0xFF64FFDA),
        accentDark = Color(0xFFFF6E40),
        primaryContainerDark = Color(0xFF004D40),
        onPrimaryContainerDark = Color(0xFFB2DFDB)
    )

    // Google Drive / Android Studio 1.x Classic: Indigo 500 / 700 + Pink A200 FAB
    Material1Module.DRIVE, Material1Module.DEFAULT -> Material1Swatch(
        barLight = Material1Tokens.ClassicIndigo500,
        statusLight = Material1Tokens.ClassicIndigo700,
        primaryLight = Material1Tokens.ClassicIndigo500,
        accentLight = Material1Tokens.ClassicPinkA200,
        primaryContainerLight = Color(0xFFC5CAE9),
        onPrimaryContainerLight = Color(0xFF1A237E),
        barDark = Material1Tokens.ClassicIndigo800,
        statusDark = Material1Tokens.ClassicIndigo900,
        primaryDark = Material1Tokens.ClassicIndigoA100,
        accentDark = Material1Tokens.ClassicPinkA200,
        primaryContainerDark = Color(0xFF1A237E),
        onPrimaryContainerDark = Color(0xFFC5CAE9)
    )

    // Google Keep 2015: Vivid Orange 600 / 800 + Material Teal 500 / A400 FAB & accents
    Material1Module.NOTES -> Material1Swatch(
        barLight = Color(0xFFFB8C00),
        statusLight = Color(0xFFEF6C00),
        primaryLight = Color(0xFFFB8C00),
        accentLight = Color(0xFF009688),
        primaryContainerLight = Color(0xFFFFE0B2),
        onPrimaryContainerLight = Color(0xFFE65100),
        barDark = Color(0xFFE65100),
        statusDark = Color(0xFFBF360C),
        primaryDark = Color(0xFFFFB74D),
        accentDark = Color(0xFF1DE9B6),
        primaryContainerDark = Color(0xFF6D2A00),
        onPrimaryContainerDark = Color(0xFFFFE0B2)
    )

    // Reminders: Deep Purple 500 / 700 + Amber A400 / A200 FAB (official 2014 Material showcase pair)
    Material1Module.REMINDERS -> Material1Swatch(
        barLight = Color(0xFF673AB7),
        statusLight = Color(0xFF512DA8),
        primaryLight = Color(0xFF673AB7),
        accentLight = Color(0xFFFFC400),
        primaryContainerLight = Color(0xFFD1C4E9),
        onPrimaryContainerLight = Color(0xFF311B92),
        barDark = Color(0xFF4527A0),
        statusDark = Color(0xFF311B92),
        primaryDark = Color(0xFFB388FF),
        accentDark = Color(0xFFFFD740),
        primaryContainerDark = Color(0xFF311B92),
        onPrimaryContainerDark = Color(0xFFD1C4E9)
    )

    // Find My: Green 600 / 800 + Amber A400 FAB
    Material1Module.FIND_MY -> Material1Swatch(
        barLight = Color(0xFF43A047),
        statusLight = Color(0xFF2E7D32),
        primaryLight = Color(0xFF43A047),
        accentLight = Color(0xFFFFC400),
        primaryContainerLight = Color(0xFFC8E6C9),
        onPrimaryContainerLight = Color(0xFF1B5E20),
        barDark = Color(0xFF2E7D32),
        statusDark = Color(0xFF1B5E20),
        primaryDark = Color(0xFF69F0AE),
        accentDark = Color(0xFFFFD740),
        primaryContainerDark = Color(0xFF1B5E20),
        onPrimaryContainerDark = Color(0xFFC8E6C9)
    )

    // Stock Android 5.0–7.1 System Settings: Blue Grey 700 / 900 ActionBar + Teal 500 icons, headers & switches!
    Material1Module.SETTINGS -> Material1Swatch(
        barLight = Color(0xFF37474F),
        statusLight = Color(0xFF263238),
        primaryLight = Color(0xFF009688),
        accentLight = Color(0xFF009688),
        primaryContainerLight = Color(0xFFB2DFDB),
        onPrimaryContainerLight = Color(0xFF004D40),
        barDark = Color(0xFF263238),
        statusDark = Color(0xFF1A2226),
        primaryDark = Color(0xFF4DB6AC),
        accentDark = Color(0xFF64FFDA),
        primaryContainerDark = Color(0xFF004D40),
        onPrimaryContainerDark = Color(0xFFB2DFDB)
    )
}

@Immutable
data class Material1ExtraColors(
    val statusBarColor: Color = Material1Tokens.ClassicIndigo700,
    val appBarContainer: Color = Material1Tokens.ClassicIndigo500,
    val appBarContent: Color = Color.White,
    val appBarSubContent: Color = Color.White.copy(alpha = 0.80f),
    val accent: Color = Material1Tokens.ClassicPinkA200,
    val onAccent: Color = Color.White,
    val isDark: Boolean = false,
    val module: Material1Module = Material1Module.DEFAULT
) {
    /** High-contrast accent color guaranteed legible as text on light paper cards (avoids yellow-on-white). */
    val readableAccentOnSurface: Color
        get() = if (!isDark && accent.luminance() > 0.52f) appBarContainer else accent
}

val LocalMaterial1Colors = staticCompositionLocalOf { Material1ExtraColors() }

internal val Material1Shapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(2.dp),
    medium = RoundedCornerShape(2.dp),
    large = RoundedCornerShape(2.dp),
    extraLarge = RoundedCornerShape(2.dp)
)

/**
 * Official 2014 Material Design 1 Roboto type scale (Title 20sp Medium, Subhead 16sp, Body 14sp, Caption 12sp, Button 14sp Medium).
 */
internal val Material1Typography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 34.sp,
        lineHeight = 40.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 32.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 0.15.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.5.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp
    )
)

/**
 * Darkens a color by [factor] (0..1) in RGB space to synthesize the classic Android 5–7
 * `colorPrimaryDark` (700-weight) status bar band from any custom ActionBar color.
 */
internal fun darkenForStatusBar(color: Color, factor: Float = 0.74f): Color = Color(
    red = (color.red * factor).coerceIn(0f, 1f),
    green = (color.green * factor).coerceIn(0f, 1f),
    blue = (color.blue * factor).coerceIn(0f, 1f),
    alpha = 1f
)

private fun legibleContentOn(background: Color): Color =
    if (background.luminance() > 0.56f) Color(0xFF212121) else Color.White

internal fun buildMaterial1SchemeForSwatch(
    darkTheme: Boolean,
    swatch: Material1Swatch,
    module: Material1Module
): Pair<ColorScheme, Material1ExtraColors> {
    if (darkTheme) {
        val bar = swatch.barDark
        val status = swatch.statusDark
        val primary = swatch.primaryDark
        val onPrimary = legibleContentOn(primary)
        val accent = swatch.accentDark
        val onAccent = legibleContentOn(accent)
        val scheme = darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = swatch.primaryContainerDark,
            onPrimaryContainer = swatch.onPrimaryContainerDark,
            secondary = accent,
            onSecondary = onAccent,
            secondaryContainer = Material1Tokens.DarkSurfaceHigh,
            onSecondaryContainer = Material1Tokens.DarkOnSurface,
            tertiary = accent,
            onTertiary = onAccent,
            tertiaryContainer = swatch.primaryContainerDark,
            onTertiaryContainer = swatch.onPrimaryContainerDark,
            background = Material1Tokens.DarkCanvas,
            onBackground = Material1Tokens.DarkOnSurface,
            surface = Material1Tokens.DarkCanvas,
            onSurface = Material1Tokens.DarkOnSurface,
            surfaceVariant = Material1Tokens.DarkPaper,
            onSurfaceVariant = Material1Tokens.DarkOnSurfaceVariant,
            surfaceTint = Color.Transparent,
            surfaceContainerLowest = Material1Tokens.DarkBar,
            surfaceContainerLow = Material1Tokens.DarkCanvas,
            surfaceContainer = Material1Tokens.DarkPaper,
            surfaceContainerHigh = Material1Tokens.DarkSurfaceHigh,
            surfaceContainerHighest = Material1Tokens.DarkSurfaceHighest,
            outline = Material1Tokens.DarkOutline,
            outlineVariant = Material1Tokens.DarkDivider,
            inverseSurface = Color(0xFFEEEEEE),
            inverseOnSurface = Color(0xFF212121),
            error = Material1Tokens.DarkError,
            onError = Color.White,
            errorContainer = Material1Tokens.DarkErrorContainer,
            onErrorContainer = Material1Tokens.DarkOnErrorContainer
        )
        val extras = Material1ExtraColors(
            statusBarColor = status,
            appBarContainer = bar,
            appBarContent = legibleContentOn(bar),
            appBarSubContent = legibleContentOn(bar).copy(alpha = 0.78f),
            accent = accent,
            onAccent = onAccent,
            isDark = true,
            module = module
        )
        return scheme to extras
    }

    val bar = swatch.barLight
    val status = swatch.statusLight
    val primary = swatch.primaryLight
    val onPrimary = legibleContentOn(primary)
    val accent = swatch.accentLight
    val onAccent = legibleContentOn(accent)
    val scheme = lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = swatch.primaryContainerLight,
        onPrimaryContainer = swatch.onPrimaryContainerLight,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = Material1Tokens.LightSurfaceHigh,
        onSecondaryContainer = Material1Tokens.LightOnSurface,
        tertiary = accent,
        onTertiary = onAccent,
        tertiaryContainer = swatch.primaryContainerLight,
        onTertiaryContainer = swatch.onPrimaryContainerLight,
        background = Material1Tokens.LightCanvas,
        onBackground = Material1Tokens.LightOnSurface,
        surface = Material1Tokens.LightPaper,
        onSurface = Material1Tokens.LightOnSurface,
        surfaceVariant = Material1Tokens.LightSurfaceHigh,
        onSurfaceVariant = Material1Tokens.LightOnSurfaceVariant,
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = Material1Tokens.LightPaper,
        surfaceContainerLow = Material1Tokens.LightCanvas,
        surfaceContainer = Material1Tokens.LightPaper,
        surfaceContainerHigh = Material1Tokens.LightSurfaceHigh,
        surfaceContainerHighest = Material1Tokens.LightSurfaceHighest,
        outline = Material1Tokens.LightOutline,
        outlineVariant = Material1Tokens.LightDivider,
        inverseSurface = Color(0xFF323232),
        inverseOnSurface = Color.White,
        error = Material1Tokens.LightError,
        onError = Color.White,
        errorContainer = Material1Tokens.LightErrorContainer,
        onErrorContainer = Material1Tokens.LightOnErrorContainer
    )
    val extras = Material1ExtraColors(
        statusBarColor = status,
        appBarContainer = bar,
        appBarContent = legibleContentOn(bar),
        appBarSubContent = legibleContentOn(bar).copy(alpha = 0.80f),
        accent = accent,
        onAccent = onAccent,
        isDark = false,
        module = module
    )
    return scheme to extras
}

/**
 * Wraps a top-level destination or Settings screen in its authentic Material 1 per-module
 * 500/700 + contrasting A200/A400 swatch with smooth animated cross-fading on tab switches.
 * Zero-cost passthrough for Material 3 / Miuix / One UI.
 */
@Composable
fun Material1ModuleTheme(
    module: Material1Module,
    content: @Composable () -> Unit
) {
    if (LocalUiStyle.current != UiStyle.MATERIAL1) {
        content()
        return
    }
    val parentM1 = LocalMaterial1Colors.current
    val darkTheme = parentM1.isDark
    val swatch = material1SwatchFor(module)
    val (targetScheme, targetExtras) = buildMaterial1SchemeForSwatch(darkTheme, swatch, module)

    val animSpec = tween<Color>(durationMillis = 220)
    val barColor by animateColorAsState(targetExtras.appBarContainer, animSpec, label = "m1ModBar")
    val statusColor by animateColorAsState(targetExtras.statusBarColor, animSpec, label = "m1ModStatus")
    val primaryColor by animateColorAsState(targetScheme.primary, animSpec, label = "m1ModPrimary")
    val accentColor by animateColorAsState(targetExtras.accent, animSpec, label = "m1ModAccent")
    val primaryContainerColor by animateColorAsState(targetScheme.primaryContainer, animSpec, label = "m1ModPrimCont")

    val animatedExtras = targetExtras.copy(
        appBarContainer = barColor,
        statusBarColor = statusColor,
        accent = accentColor,
        onAccent = legibleContentOn(accentColor),
        appBarContent = legibleContentOn(barColor),
        appBarSubContent = legibleContentOn(barColor).copy(alpha = if (darkTheme) 0.78f else 0.80f)
    )
    val animatedScheme = targetScheme.copy(
        primary = primaryColor,
        onPrimary = legibleContentOn(primaryColor),
        primaryContainer = primaryContainerColor,
        secondary = accentColor,
        onSecondary = legibleContentOn(accentColor),
        tertiary = accentColor,
        onTertiary = legibleContentOn(accentColor)
    )

    CompositionLocalProvider(LocalMaterial1Colors provides animatedExtras) {
        MaterialTheme(
            colorScheme = animatedScheme,
            shapes = Material1Shapes,
            typography = Material1Typography,
            content = content
        )
    }
}

@Composable
internal fun Material1ThemeRoot(
    themeMode: ThemeMode,
    @Suppress("UNUSED_PARAMETER") dynamicColor: Boolean,
    @Suppress("UNUSED_PARAMETER") colorPalette: AppColorPalette,
    @Suppress("UNUSED_PARAMETER") customSeedArgb: Int,
    content: @Composable () -> Unit
) {
    // Authentic 2014–2016 Material Design 1 predated Android 12 Monet dynamic color:
    // always use bold, saturated 500/700 + contrasting A200/A400 swatches (Indigo + Pink default,
    // overridden per-module by Material1ModuleTheme).
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val (colorScheme, extras) = buildMaterial1SchemeForSwatch(
        darkTheme = darkTheme,
        swatch = material1SwatchFor(Material1Module.DEFAULT),
        module = Material1Module.DEFAULT
    )

    val lightStatusBarIcons = extras.statusBarColor.luminance() > 0.56f
    LaunchedEffect(darkTheme, lightStatusBarIcons) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightStatusBarIcons
            isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalMaterial1Colors provides extras) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = Material1Shapes,
            typography = Material1Typography,
            content = content
        )
    }
}
