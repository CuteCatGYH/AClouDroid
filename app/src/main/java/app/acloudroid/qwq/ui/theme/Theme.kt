package app.acloudroid.qwq.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowInsetsControllerCompat
import app.acloudroid.qwq.ui.design.AppMaterialConfig
import app.acloudroid.qwq.ui.design.LocalAppMaterialConfig

// Default palette extracted from Samsung Galaxy (SM-F9760) dynamic color
// (seed #FFC3A4A0, TONAL_SPOT — dusty rose pink).
internal val DefaultDarkColorScheme = darkColorScheme(
    primary = Color(0xFFF9B6AD),
    onPrimary = Color(0xFF61332D),
    primaryContainer = Color(0xFF76453E),
    onPrimaryContainer = Color(0xFFFFDBD6),
    inversePrimary = Color(0xFF8C4E45),
    secondary = Color(0xFFE7BDB7),
    onSecondary = Color(0xFF563935),
    secondaryContainer = Color(0xFF513430),
    onSecondaryContainer = Color(0xFFDFB6B0),
    tertiary = Color(0xFFFACD90),
    onTertiary = Color(0xFF624313),
    tertiaryContainer = Color(0xFFEBBF83),
    onTertiaryContainer = Color(0xFF573A0A),
    background = Color(0xFF130D0B),
    onBackground = Color(0xFFF9E0DC),
    surface = Color(0xFF130D0B),
    onSurface = Color(0xFFF9E0DC),
    surfaceVariant = Color(0xFF302220),
    onSurfaceVariant = Color(0xFFBCA6A3),
    surfaceTint = Color(0xFFF9B6AD),
    inverseSurface = Color(0xFFFFF8F7),
    inverseOnSurface = Color(0xFF3E2F2D),
    error = Color(0xFFF97386),
    onError = Color(0xFF490013),
    errorContainer = Color(0xFF871C34),
    onErrorContainer = Color(0xFFFF97A3),
    outline = Color(0xFF84716E),
    outlineVariant = Color(0xFF554442),
    surfaceBright = Color(0xFF372927),
    surfaceDim = Color(0xFF130D0B),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF1A1110),
    surfaceContainer = Color(0xFF221715),
    surfaceContainerHigh = Color(0xFF291D1B),
    surfaceContainerHighest = Color(0xFF302220),
    primaryFixed = Color(0xFFF9B6AD),
    primaryFixedDim = Color(0xFFEAA99F),
    onPrimaryFixed = Color(0xFF49201B),
    onPrimaryFixedVariant = Color(0xFF6C3C35),
    secondaryFixed = Color(0xFFFFDAD5),
    secondaryFixedDim = Color(0xFFF6CAC4),
    onSecondaryFixed = Color(0xFF553834),
    onSecondaryFixedVariant = Color(0xFF74544F),
    tertiaryFixed = Color(0xFFEBBF83),
    tertiaryFixedDim = Color(0xFFDDB177),
    onTertiaryFixed = Color(0xFF3F2700),
    onTertiaryFixedVariant = Color(0xFF624313)
)

internal val DefaultLightColorScheme = lightColorScheme(
    primary = Color(0xFF8C4E45),
    onPrimary = Color(0xFFFFF7F6),
    primaryContainer = Color(0xFFFAAA9E),
    onPrimaryContainer = Color(0xFF602A23),
    inversePrimary = Color(0xFFF9B6AD),
    secondary = Color(0xFF785752),
    onSecondary = Color(0xFFFFF7F6),
    secondaryContainer = Color(0xFFFFDAD5),
    onSecondaryContainer = Color(0xFF694A45),
    tertiary = Color(0xFF7A5927),
    onTertiary = Color(0xFFFFF8F2),
    tertiaryContainer = Color(0xFFEBBF83),
    onTertiaryContainer = Color(0xFF573A0A),
    background = Color(0xFFFFF8F7),
    onBackground = Color(0xFF3E2F2D),
    surface = Color(0xFFFFF8F7),
    onSurface = Color(0xFF3E2F2D),
    surfaceVariant = Color(0xFFF6DDD9),
    onSurfaceVariant = Color(0xFF6D5B58),
    surfaceTint = Color(0xFF8C4E45),
    inverseSurface = Color(0xFF130D0B),
    inverseOnSurface = Color(0xFFF9E0DC),
    error = Color(0xFFA8364B),
    onError = Color(0xFFFFF7F7),
    errorContainer = Color(0xFFF97386),
    onErrorContainer = Color(0xFF6E0523),
    outline = Color(0xFF8A7673),
    outlineVariant = Color(0xFFC3ADAA),
    surfaceBright = Color(0xFFFFF8F7),
    surfaceDim = Color(0xFFEDD5D1),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF0EE),
    surfaceContainer = Color(0xFFFEE9E6),
    surfaceContainerHigh = Color(0xFFFAE3E0),
    surfaceContainerHighest = Color(0xFFF6DDD9),
    primaryFixed = Color(0xFFF9B6AD),
    primaryFixedDim = Color(0xFFEAA99F),
    onPrimaryFixed = Color(0xFF49201B),
    onPrimaryFixedVariant = Color(0xFF6C3C35),
    secondaryFixed = Color(0xFFFFDAD5),
    secondaryFixedDim = Color(0xFFF6CAC4),
    onSecondaryFixed = Color(0xFF553834),
    onSecondaryFixedVariant = Color(0xFF74544F),
    tertiaryFixed = Color(0xFFEBBF83),
    tertiaryFixedDim = Color(0xFFDDB177),
    onTertiaryFixed = Color(0xFF3F2700),
    onTertiaryFixedVariant = Color(0xFF624313)
)

@Composable
fun IClouDroidTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    colorPalette: AppColorPalette = AppColorPalette.ROSE_PINK,
    customSeedArgb: Int = AppColorPalette.DEFAULT_CUSTOM_SEED_ARGB,
    uiStyle: UiStyle = UiStyle.MATERIAL,
    materialConfig: AppMaterialConfig = AppMaterialConfig(),
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalUiStyle provides uiStyle,
        LocalAppMaterialConfig provides materialConfig
    ) {
        when (uiStyle) {
            UiStyle.MIUIX -> {
                MiuixThemeRoot(
                    themeMode = themeMode,
                    dynamicColor = dynamicColor,
                    colorPalette = colorPalette,
                    customSeedArgb = customSeedArgb,
                    content = content
                )
            }

            UiStyle.ONE_UI -> {
                OneUIThemeRoot(
                    themeMode = themeMode,
                    dynamicColor = dynamicColor,
                    colorPalette = colorPalette,
                    customSeedArgb = customSeedArgb,
                    content = content
                )
            }

            UiStyle.MATERIAL -> {
                MaterialThemeRoot(
                    themeMode = themeMode,
                    dynamicColor = dynamicColor,
                    colorPalette = colorPalette,
                    customSeedArgb = customSeedArgb,
                    content = content
                )
            }

            UiStyle.MATERIAL1 -> {
                Material1ThemeRoot(
                    themeMode = themeMode,
                    dynamicColor = dynamicColor,
                    colorPalette = colorPalette,
                    customSeedArgb = customSeedArgb,
                    content = content
                )
            }
        }
    }
}

@Composable
private fun MaterialThemeRoot(
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    colorPalette: AppColorPalette,
    customSeedArgb: Int,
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

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> colorPalette.resolveColorScheme(darkTheme, customSeedArgb)
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        content = content
    )
}
