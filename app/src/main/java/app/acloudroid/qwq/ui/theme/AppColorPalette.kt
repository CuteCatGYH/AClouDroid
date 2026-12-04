package app.acloudroid.qwq.ui.theme

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import app.acloudroid.qwq.R
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.DynamicScheme
import com.materialkolor.scheme.SchemeTonalSpot
import java.util.concurrent.ConcurrentHashMap

/**
 * Built-in static theme color palettes selectable in Settings.
 *
 * Order:
 *  1. [ROSE_PINK] — Samsung Galaxy dusty-rose dynamic palette (`#C3A4A0`, app default)
 *  2. [CLASSIC_BLUE] — Original app default blue (Material Glimpse Blue / Samsung Blue / HyperOS Blue)
 *  3..20. Presets extracted from PiliPlus (`colorThemeTypes` palette set)
 */
enum class AppColorPalette(
    val storageKey: String,
    @get:StringRes val labelRes: Int,
    val seedColor: Color
) {
    ROSE_PINK("rose_pink", R.string.palette_rose_pink, Color(0xFFC3A4A0)),
    CLASSIC_BLUE("classic_blue", R.string.palette_classic_blue, Color(0xFF0061A4)),
    DEFAULT_GREEN("default_green", R.string.palette_default_green, Color(0xFF5CB67B)),
    PINK("pink", R.string.palette_pink, Color(0xFFE91E63)),
    RED("red", R.string.palette_red, Color(0xFFF44336)),
    ORANGE("orange", R.string.palette_orange, Color(0xFFFF9800)),
    AMBER("amber", R.string.palette_amber, Color(0xFFFFC107)),
    YELLOW("yellow", R.string.palette_yellow, Color(0xFFFFEB3B)),
    LIME("lime", R.string.palette_lime, Color(0xFFCDDC39)),
    LIGHT_GREEN("light_green", R.string.palette_light_green, Color(0xFF8BC34A)),
    GREEN("green", R.string.palette_green, Color(0xFF4CAF50)),
    TEAL("teal", R.string.palette_teal, Color(0xFF009688)),
    CYAN("cyan", R.string.palette_cyan, Color(0xFF00BCD4)),
    LIGHT_BLUE("light_blue", R.string.palette_light_blue, Color(0xFF03A9F4)),
    INDIGO("indigo", R.string.palette_indigo, Color(0xFF3F51B5)),
    PURPLE("purple", R.string.palette_purple, Color(0xFF9C27B0)),
    DEEP_PURPLE("deep_purple", R.string.palette_deep_purple, Color(0xFF673AB7)),
    BLUE_GREY("blue_grey", R.string.palette_blue_grey, Color(0xFF607D8B)),
    BROWN("brown", R.string.palette_brown, Color(0xFF795548)),
    GREY("grey", R.string.palette_grey, Color(0xFF9E9E9E)),
    CUSTOM("custom", R.string.palette_custom, Color(0xFFC3A4A0));

    /**
     * Resolves the full Material 3 [ColorScheme] for this palette in light or dark mode.
     * Preset results are cached in memory so recompositions and swatch grids stay allocation-free.
     */
    fun resolveColorScheme(
        darkTheme: Boolean,
        customSeedArgb: Int = DEFAULT_CUSTOM_SEED_ARGB
    ): ColorScheme {
        if (this == ROSE_PINK) {
            return if (darkTheme) DefaultDarkColorScheme else DefaultLightColorScheme
        }
        if (this == CUSTOM) {
            val opaque = normalizeOpaqueArgb(customSeedArgb)
            return customSchemeCache.getOrPut(opaque to darkTheme) {
                if (customSchemeCache.size >= MAX_CUSTOM_CACHE_ENTRIES) {
                    customSchemeCache.clear()
                }
                buildTonalSpotScheme(Color(opaque), darkTheme)
            }
        }
        return schemeCache.getOrPut(this to darkTheme) {
            if (this == CLASSIC_BLUE) {
                buildClassicBlueScheme(darkTheme)
            } else {
                buildTonalSpotScheme(seedColor, darkTheme)
            }
        }
    }

    companion object {
        const val DEFAULT_CUSTOM_SEED_ARGB: Int = 0xFFC3A4A0.toInt()
        private const val MAX_CUSTOM_CACHE_ENTRIES = 64

        private val schemeCache = ConcurrentHashMap<Pair<AppColorPalette, Boolean>, ColorScheme>()
        private val customSchemeCache = ConcurrentHashMap<Pair<Int, Boolean>, ColorScheme>()

        fun fromStorageKey(key: String?): AppColorPalette {
            if (key.isNullOrBlank()) return ROSE_PINK
            return entries.firstOrNull {
                it.storageKey.equals(key, ignoreCase = true) ||
                    it.name.equals(key, ignoreCase = true)
            } ?: ROSE_PINK
        }

        fun normalizeOpaqueArgb(argb: Int): Int = argb or 0xFF000000.toInt()

        /**
         * Parses a user-entered hex color string (`#RGB`, `#RRGGBB`, `#AARRGGBB`, with or without
         * leading `#` / `0x`) into an opaque ARGB int, or returns `null` if invalid.
         */
        fun parseHexColorArgb(raw: String): Int? {
            val cleaned = raw.trim()
                .removePrefix("#")
                .removePrefix("0x")
                .removePrefix("0X")
                .trim()
            val rgbHex = when (cleaned.length) {
                3 -> buildString(6) {
                    for (c in cleaned) {
                        append(c)
                        append(c)
                    }
                }
                6 -> cleaned
                8 -> cleaned.substring(2)
                else -> return null
            }
            val rgb = rgbHex.toIntOrNull(16) ?: return null
            return 0xFF000000.toInt() or rgb
        }

        fun formatHexColor(argb: Int): String {
            return String.format("#%06X", argb and 0x00FFFFFF)
        }

        fun extractRgb(argb: Int): Triple<Int, Int, Int> {
            return Triple(
                (argb shr 16) and 0xFF,
                (argb shr 8) and 0xFF,
                argb and 0xFF
            )
        }

        /**
         * Parses user-entered decimal R/G/B strings (each in `0..255`) into an opaque ARGB int,
         * or returns `null` if any channel is blank, non-numeric, or out of range.
         */
        fun parseRgbColorArgb(rRaw: String, gRaw: String, bRaw: String): Int? {
            val r = rRaw.trim().toIntOrNull()?.takeIf { it in 0..255 } ?: return null
            val g = gRaw.trim().toIntOrNull()?.takeIf { it in 0..255 } ?: return null
            val b = bRaw.trim().toIntOrNull()?.takeIf { it in 0..255 } ?: return null
            return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
        }

        fun formatRgbColor(argb: Int): String {
            val (r, g, b) = extractRgb(argb)
            return "RGB($r, $g, $b)"
        }
    }
}

private fun buildTonalSpotScheme(seed: Color, darkTheme: Boolean): ColorScheme {
    val scheme = SchemeTonalSpot(
        sourceColorHct = Hct.fromInt(seed.toArgb()),
        isDark = darkTheme,
        contrastLevel = 0.0,
        specVersion = ColorSpec.SpecVersion.SPEC_2021,
        platform = DynamicScheme.Platform.PHONE
    )
    return scheme.toMaterialColorScheme(darkTheme)
}

/**
 * Preserves the original Glimpse-inspired Material 3 blue accent/surface roles while filling
 * out all Material 3 container/outline/fixed tokens cleanly from the same `#0061A4` seed.
 */
private fun buildClassicBlueScheme(darkTheme: Boolean): ColorScheme {
    val base = buildTonalSpotScheme(Color(0xFF0061A4), darkTheme)
    return if (darkTheme) {
        base.copy(
            primary = Color(0xFF90CAF9),
            onPrimary = Color(0xFF003258),
            primaryContainer = Color(0xFF00497D),
            onPrimaryContainer = Color(0xFFD1E4FF),
            secondary = Color(0xFFBBC7DB),
            onSecondary = Color(0xFF253140),
            secondaryContainer = Color(0xFF3B4858),
            onSecondaryContainer = Color(0xFFD7E3F7),
            background = Color(0xFF111318),
            onBackground = Color(0xFFE2E2E9),
            surface = Color(0xFF111318),
            onSurface = Color(0xFFE2E2E9),
            surfaceVariant = Color(0xFF1E2128),
            onSurfaceVariant = Color(0xFFC4C6D0)
        )
    } else {
        base.copy(
            primary = Color(0xFF0061A4),
            onPrimary = Color(0xFFFFFFFF),
            primaryContainer = Color(0xFFD1E4FF),
            onPrimaryContainer = Color(0xFF001D36),
            secondary = Color(0xFF535F70),
            onSecondary = Color(0xFFFFFFFF),
            secondaryContainer = Color(0xFFD7E3F7),
            onSecondaryContainer = Color(0xFF101C2B),
            background = Color(0xFFFDFCFF),
            onBackground = Color(0xFF1A1C1E),
            surface = Color(0xFFFDFCFF),
            onSurface = Color(0xFF1A1C1E),
            surfaceVariant = Color(0xFFDFE2EB),
            onSurfaceVariant = Color(0xFF43474E)
        )
    }
}

private fun DynamicScheme.toMaterialColorScheme(darkTheme: Boolean): ColorScheme {
    return if (darkTheme) {
        darkColorScheme(
            primary = Color(primary),
            onPrimary = Color(onPrimary),
            primaryContainer = Color(primaryContainer),
            onPrimaryContainer = Color(onPrimaryContainer),
            inversePrimary = Color(inversePrimary),
            secondary = Color(secondary),
            onSecondary = Color(onSecondary),
            secondaryContainer = Color(secondaryContainer),
            onSecondaryContainer = Color(onSecondaryContainer),
            tertiary = Color(tertiary),
            onTertiary = Color(onTertiary),
            tertiaryContainer = Color(tertiaryContainer),
            onTertiaryContainer = Color(onTertiaryContainer),
            background = Color(background),
            onBackground = Color(onBackground),
            surface = Color(surface),
            onSurface = Color(onSurface),
            surfaceVariant = Color(surfaceVariant),
            onSurfaceVariant = Color(onSurfaceVariant),
            surfaceTint = Color(surfaceTint),
            inverseSurface = Color(inverseSurface),
            inverseOnSurface = Color(inverseOnSurface),
            error = Color(error),
            onError = Color(onError),
            errorContainer = Color(errorContainer),
            onErrorContainer = Color(onErrorContainer),
            outline = Color(outline),
            outlineVariant = Color(outlineVariant),
            scrim = Color(scrim),
            surfaceBright = Color(surfaceBright),
            surfaceDim = Color(surfaceDim),
            surfaceContainerLowest = Color(surfaceContainerLowest),
            surfaceContainerLow = Color(surfaceContainerLow),
            surfaceContainer = Color(surfaceContainer),
            surfaceContainerHigh = Color(surfaceContainerHigh),
            surfaceContainerHighest = Color(surfaceContainerHighest),
            primaryFixed = Color(primaryFixed),
            primaryFixedDim = Color(primaryFixedDim),
            onPrimaryFixed = Color(onPrimaryFixed),
            onPrimaryFixedVariant = Color(onPrimaryFixedVariant),
            secondaryFixed = Color(secondaryFixed),
            secondaryFixedDim = Color(secondaryFixedDim),
            onSecondaryFixed = Color(onSecondaryFixed),
            onSecondaryFixedVariant = Color(onSecondaryFixedVariant),
            tertiaryFixed = Color(tertiaryFixed),
            tertiaryFixedDim = Color(tertiaryFixedDim),
            onTertiaryFixed = Color(onTertiaryFixed),
            onTertiaryFixedVariant = Color(onTertiaryFixedVariant)
        )
    } else {
        lightColorScheme(
            primary = Color(primary),
            onPrimary = Color(onPrimary),
            primaryContainer = Color(primaryContainer),
            onPrimaryContainer = Color(onPrimaryContainer),
            inversePrimary = Color(inversePrimary),
            secondary = Color(secondary),
            onSecondary = Color(onSecondary),
            secondaryContainer = Color(secondaryContainer),
            onSecondaryContainer = Color(onSecondaryContainer),
            tertiary = Color(tertiary),
            onTertiary = Color(onTertiary),
            tertiaryContainer = Color(tertiaryContainer),
            onTertiaryContainer = Color(onTertiaryContainer),
            background = Color(background),
            onBackground = Color(onBackground),
            surface = Color(surface),
            onSurface = Color(onSurface),
            surfaceVariant = Color(surfaceVariant),
            onSurfaceVariant = Color(onSurfaceVariant),
            surfaceTint = Color(surfaceTint),
            inverseSurface = Color(inverseSurface),
            inverseOnSurface = Color(inverseOnSurface),
            error = Color(error),
            onError = Color(onError),
            errorContainer = Color(errorContainer),
            onErrorContainer = Color(onErrorContainer),
            outline = Color(outline),
            outlineVariant = Color(outlineVariant),
            scrim = Color(scrim),
            surfaceBright = Color(surfaceBright),
            surfaceDim = Color(surfaceDim),
            surfaceContainerLowest = Color(surfaceContainerLowest),
            surfaceContainerLow = Color(surfaceContainerLow),
            surfaceContainer = Color(surfaceContainer),
            surfaceContainerHigh = Color(surfaceContainerHigh),
            surfaceContainerHighest = Color(surfaceContainerHighest),
            primaryFixed = Color(primaryFixed),
            primaryFixedDim = Color(primaryFixedDim),
            onPrimaryFixed = Color(onPrimaryFixed),
            onPrimaryFixedVariant = Color(onPrimaryFixedVariant),
            secondaryFixed = Color(secondaryFixed),
            secondaryFixedDim = Color(secondaryFixedDim),
            onSecondaryFixed = Color(onSecondaryFixed),
            onSecondaryFixedVariant = Color(onSecondaryFixedVariant),
            tertiaryFixed = Color(tertiaryFixed),
            tertiaryFixedDim = Color(tertiaryFixedDim),
            onTertiaryFixed = Color(onTertiaryFixed),
            onTertiaryFixedVariant = Color(onTertiaryFixedVariant)
        )
    }
}
