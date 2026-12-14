package app.acloudroid.qwq.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val DividerInset = 18.dp
    val ScreenPaddingCompact = 10.dp
    val ScreenPaddingWide = 24.dp
    val CardInnerPadding = 18.dp
    val ListItemMinHeight = 52.dp
    val CollapsedTopBarHeight = 64.dp
    val SwitchWidth = 32.dp
    val SwitchHeight = 20.dp
    val SegmentSelected = Color(0xFF4D4D52)

    // Light palette: SESL9 gray L3 canvas + L1 focus blocks
    val LightCanvas = Color(0xFFF3F3F5)
    val LightCard = Color(0xFFFCFCFF)
    val LightCardHigh = Color(0xFFE9E9EC)
    val LightCardHighest = Color(0xFFE4E4E7)
    val LightPopup = Color(0xFFFCFCFF)
    val LightSubheader = Color(0xFF848487)
    val LightOnSurface = Color(0xFF010102)
    val LightOnSurfaceVariant = Color(0xFF636368)
    val LightOutline = Color(0xFFCCCCCE)
    val LightDivider = Color(0xFFE4E4E7)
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

    // Dark palette: SESL9 AMOLED D1 canvas + D3 focus blocks
    val DarkCanvas = Color(0xFF010102)
    val DarkCard = Color(0xFF17171A)
    val DarkCardHigh = Color(0xFF252528)
    val DarkCardHighest = Color(0xFF3A3A3D)
    val DarkPopup = Color(0xFF252528)
    val DarkSubheader = Color(0xFFA3A3A7)
    val DarkOnSurface = Color(0xFFFCFCFF)
    val DarkOnSurfaceVariant = Color(0xFFB7B7BB)
    val DarkOutline = Color(0xFF636368)
    val DarkDivider = Color(0xFF3A3A3D)
    val DarkPrimary = DefaultDarkColorScheme.primary
    val DarkOnPrimary = DefaultDarkColorScheme.onPrimary
    val DarkPrimaryContainer = DefaultDarkColorScheme.primaryContainer
    val DarkOnPrimaryContainer = DefaultDarkColorScheme.onPrimaryContainer
    val DarkSecondary = DefaultDarkColorScheme.secondary
    val DarkOnSecondary = DefaultDarkColorScheme.onSecondary
    val DarkSecondaryContainer = DefaultDarkColorScheme.secondaryContainer
    val DarkOnSecondaryContainer = DefaultDarkColorScheme.onSecondaryContainer
    val DarkError = Color(0xFFF56962)
    val DarkOnError = Color(0xFFFFFFFF)
    val DarkErrorContainer = Color(0xFF3B1312)
    val DarkOnErrorContainer = Color(0xFFFFDAD6)

    // Classic Samsung Blue accents (used when AppColorPalette.CLASSIC_BLUE is selected)
    val ClassicBlueLightPrimary = Color(0xFF387AFF)
    val ClassicBlueLightOnPrimary = Color(0xFFFFFFFF)
    val ClassicBlueLightPrimaryContainer = Color(0xFFDCEEFF)
    val ClassicBlueLightOnPrimaryContainer = Color(0xFF004A99)
    val ClassicBlueLightSecondary = Color(0xFF5A5D66)
    val ClassicBlueLightOnSecondary = Color(0xFFFFFFFF)
    val ClassicBlueLightSecondaryContainer = Color(0xFFEBEBF0)
    val ClassicBlueLightOnSecondaryContainer = Color(0xFF1E1E22)

    val ClassicBlueDarkPrimary = Color(0xFF387AFF)
    val ClassicBlueDarkOnPrimary = Color(0xFFFFFFFF)
    val ClassicBlueDarkPrimaryContainer = Color(0xFF142D4C)
    val ClassicBlueDarkOnPrimaryContainer = Color(0xFFB8D9FF)
    val ClassicBlueDarkSecondary = Color(0xFFAEAEB6)
    val ClassicBlueDarkOnSecondary = Color(0xFF1A1A1E)
    val ClassicBlueDarkSecondaryContainer = Color(0xFF27272D)
    val ClassicBlueDarkOnSecondaryContainer = Color(0xFFE8E8EE)
}

/**
 * Motion curves, travel distances, and scrim opacity tokens from SESL9 dialog & popup animations.
 */
object OneUIMotion {
    val SineOut80 = CubicBezierEasing(0.17f, 0.17f, 0.2f, 1.0f)
    val SineInOut80 = CubicBezierEasing(0.33f, 0.0f, 0.2f, 1.0f)
    val Elastic50 = CubicBezierEasing(0.22f, 0.25f, 0.0f, 1.0f)
    val DialogTravelDistance = 36.dp
    const val DialogEnterDurationMs = 300
    const val DialogEnterAlphaMs = 150
    const val DialogExitDurationMs = 300
    const val DialogExitAlphaMs = 100
    const val DialogDismissDelayMs = 160L
    const val DialogScrimAlphaDark = 0.65f
    const val DialogScrimAlphaLight = 0.18f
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
            surfaceBright = OneUITokens.DarkPopup,
            surfaceDim = OneUITokens.DarkCanvas,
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
            surfaceBright = OneUITokens.LightPopup,
            surfaceDim = OneUITokens.LightCanvas,
            outline = OneUITokens.LightOutline,
            outlineVariant = OneUITokens.LightDivider,
            error = OneUITokens.LightError,
            onError = OneUITokens.LightOnError,
            errorContainer = OneUITokens.LightErrorContainer,
            onErrorContainer = OneUITokens.LightOnErrorContainer
        )
    }
}

private val DefaultOneUITypography = Typography()

internal val OneUITypography = DefaultOneUITypography.copy(
    bodyLarge = DefaultOneUITypography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 22.sp),
    bodyMedium = DefaultOneUITypography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 20.sp),
    bodySmall = DefaultOneUITypography.bodySmall.copy(fontSize = 13.sp, lineHeight = 17.sp),
    labelLarge = DefaultOneUITypography.labelLarge.copy(fontSize = 13.sp, lineHeight = 17.sp),
    titleLarge = DefaultOneUITypography.titleLarge.copy(
        fontSize = 19.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = DefaultOneUITypography.titleMedium.copy(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    headlineLarge = DefaultOneUITypography.headlineLarge.copy(
        fontSize = 34.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.SemiBold
    )
)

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
        typography = OneUITypography,
        content = content
    )
}
