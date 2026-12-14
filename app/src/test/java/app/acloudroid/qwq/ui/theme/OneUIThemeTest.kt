package app.acloudroid.qwq.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OneUIThemeTest {

    @Test
    fun `light scheme preserves alabaster canvas pure white focus cards and default rose accent`() {
        val scheme = buildOneUIColorScheme(darkTheme = false, dynamicSource = null)
        assertEquals(OneUITokens.LightCanvas, scheme.background)
        assertEquals(OneUITokens.LightCanvas, scheme.surface)
        assertEquals(OneUITokens.LightCard, scheme.surfaceContainer)
        assertEquals(DefaultLightColorScheme.primary, scheme.primary)
        assertEquals(DefaultLightColorScheme.primaryContainer, scheme.primaryContainer)
        assertEquals(Color.Transparent, scheme.surfaceTint)
        assertNotEquals(scheme.surface, scheme.surfaceContainer)
    }

    @Test
    fun `dark scheme preserves AMOLED near-black canvas graphite focus cards and default rose accent`() {
        val scheme = buildOneUIColorScheme(darkTheme = true, dynamicSource = null)
        assertEquals(OneUITokens.DarkCanvas, scheme.background)
        assertEquals(OneUITokens.DarkCanvas, scheme.surface)
        assertEquals(OneUITokens.DarkCard, scheme.surfaceContainer)
        assertEquals(DefaultDarkColorScheme.primary, scheme.primary)
        assertEquals(DefaultDarkColorScheme.primaryContainer, scheme.primaryContainer)
        assertEquals(Color.Transparent, scheme.surfaceTint)
        assertNotEquals(scheme.surface, scheme.surfaceContainer)
    }

    @Test
    fun `surfaceBright matches One UI popup and dialog elevated surface`() {
        assertEquals(OneUITokens.LightPopup, buildOneUIColorScheme(darkTheme = false).surfaceBright)
        assertEquals(OneUITokens.DarkPopup, buildOneUIColorScheme(darkTheme = true).surfaceBright)
    }

    @Test
    fun `OneUIMotion follows SESL9 SineOut80 easing and light or dark scrim dim amounts`() {
        assertEquals(0f, OneUIMotion.SineOut80.transform(0f), 0.0001f)
        assertEquals(1f, OneUIMotion.SineOut80.transform(1f), 0.0001f)
        assertTrue(OneUIMotion.SineOut80.transform(0.5f) > 0.8f)
        assertEquals(0.18f, OneUIMotion.DialogScrimAlphaLight, 0.0001f)
        assertEquals(0.65f, OneUIMotion.DialogScrimAlphaDark, 0.0001f)
    }

    @Test
    fun `default Material and Miuix palettes align with Samsung rose dynamic colors`() {
        assertEquals(Color(0xFF8C4E45), DefaultLightColorScheme.primary)
        assertEquals(Color(0xFFFFF8F7), DefaultLightColorScheme.background)
        assertEquals(Color(0xFFF9B6AD), DefaultDarkColorScheme.primary)
        assertEquals(Color(0xFF130D0B), DefaultDarkColorScheme.background)

        val miuixLight = buildDefaultMiuixColors(darkTheme = false)
        val miuixDark = buildDefaultMiuixColors(darkTheme = true)
        val bridgedLight = miuixToMaterialColorScheme(miuixLight, darkTheme = false)
        val bridgedDark = miuixToMaterialColorScheme(miuixDark, darkTheme = true)
        assertEquals(miuixLight.primary, bridgedLight.primary)
        assertEquals(miuixLight.secondaryContainer, bridgedLight.primaryContainer)
        assertEquals(miuixDark.primary, bridgedDark.primary)
        assertEquals(miuixDark.secondaryContainer, bridgedDark.primaryContainer)
    }

    @Test
    fun `monet dynamic source tints accents while keeping One UI canvas and card contrast intact`() {
        val accent = Color(0xFF8B5000)
        val container = Color(0xFFFFDCC2)
        val monetLight = lightColorScheme(primary = accent, primaryContainer = container)
        val lightScheme = buildOneUIColorScheme(darkTheme = false, dynamicSource = monetLight)
        assertEquals(accent, lightScheme.primary)
        assertEquals(container, lightScheme.primaryContainer)
        assertEquals(OneUITokens.LightCanvas, lightScheme.surface)
        assertEquals(OneUITokens.LightCard, lightScheme.surfaceContainer)

        val monetDark = darkColorScheme(primary = Color(0xFFFFB870), primaryContainer = Color(0xFF693C00))
        val darkScheme = buildOneUIColorScheme(darkTheme = true, dynamicSource = monetDark)
        assertEquals(Color(0xFFFFB870), darkScheme.primary)
        assertEquals(OneUITokens.DarkCanvas, darkScheme.surface)
        assertEquals(OneUITokens.DarkCard, darkScheme.surfaceContainer)
    }

    @Test
    fun `palette order starts with rose pink then classic blue and resolves across all styles`() {
        assertEquals(AppColorPalette.ROSE_PINK, AppColorPalette.entries[0])
        assertEquals(AppColorPalette.CLASSIC_BLUE, AppColorPalette.entries[1])
        assertEquals(AppColorPalette.CUSTOM, AppColorPalette.entries.last())
        assertEquals(21, AppColorPalette.entries.size)
        assertEquals(AppColorPalette.ROSE_PINK, AppColorPalette.fromStorageKey(null))
        assertEquals(AppColorPalette.ROSE_PINK, AppColorPalette.fromStorageKey("unknown"))
        assertEquals(AppColorPalette.CLASSIC_BLUE, AppColorPalette.fromStorageKey("classic_blue"))
        assertEquals(AppColorPalette.AMBER, AppColorPalette.fromStorageKey("amber"))
        assertEquals(AppColorPalette.CUSTOM, AppColorPalette.fromStorageKey("custom"))

        // Hex parsing & formatting
        assertEquals(0xFFC3A4A0.toInt(), AppColorPalette.parseHexColorArgb("#C3A4A0"))
        assertEquals(0xFFC3A4A0.toInt(), AppColorPalette.parseHexColorArgb("c3a4a0"))
        assertEquals(0xFFFF88AA.toInt(), AppColorPalette.parseHexColorArgb("#F8A"))
        assertEquals(0xFF123456.toInt(), AppColorPalette.parseHexColorArgb("0x80123456"))
        assertEquals(null, AppColorPalette.parseHexColorArgb("#GGGGGG"))
        assertEquals(null, AppColorPalette.parseHexColorArgb("#1234"))
        assertEquals("#C3A4A0", AppColorPalette.formatHexColor(0xFFC3A4A0.toInt()))

        // RGB parsing, extraction & formatting
        assertEquals(0xFFC3A4A0.toInt(), AppColorPalette.parseRgbColorArgb("195", "164", "160"))
        assertEquals(0xFF000000.toInt(), AppColorPalette.parseRgbColorArgb("0", "0", "0"))
        assertEquals(0xFFFFFFFF.toInt(), AppColorPalette.parseRgbColorArgb("255", "255", "255"))
        assertEquals(null, AppColorPalette.parseRgbColorArgb("256", "0", "0"))
        assertEquals(null, AppColorPalette.parseRgbColorArgb("-1", "0", "0"))
        assertEquals(null, AppColorPalette.parseRgbColorArgb("", "128", "128"))
        assertEquals(Triple(195, 164, 160), AppColorPalette.extractRgb(0xFFC3A4A0.toInt()))
        assertEquals("RGB(195, 164, 160)", AppColorPalette.formatRgbColor(0xFFC3A4A0.toInt()))

        // Custom color generates distinct schemes for different seeds
        val customPink = AppColorPalette.CUSTOM.resolveColorScheme(darkTheme = false, customSeedArgb = 0xFFE91E63.toInt())
        val customTeal = AppColorPalette.CUSTOM.resolveColorScheme(darkTheme = false, customSeedArgb = 0xFF009688.toInt())
        assertNotEquals(customPink.primary, customTeal.primary)

        // Classic blue restores original Glimpse Material blue and One UI Samsung blue
        assertEquals(Color(0xFF0061A4), AppColorPalette.CLASSIC_BLUE.resolveColorScheme(darkTheme = false).primary)
        assertEquals(Color(0xFF90CAF9), AppColorPalette.CLASSIC_BLUE.resolveColorScheme(darkTheme = true).primary)
        assertEquals(
            OneUITokens.ClassicBlueLightPrimary,
            resolveOneUIPaletteSource(AppColorPalette.CLASSIC_BLUE, darkTheme = false).primary
        )
        assertEquals(
            OneUITokens.ClassicBlueDarkPrimary,
            resolveOneUIPaletteSource(AppColorPalette.CLASSIC_BLUE, darkTheme = true).primary
        )

        // Every palette resolves cleanly in both light and dark modes for Material, One UI, and Miuix
        for (palette in AppColorPalette.entries) {
            for (dark in listOf(false, true)) {
                val md3 = palette.resolveColorScheme(dark, customSeedArgb = 0xFF7B61FF.toInt())
                val oneUi = buildOneUIColorScheme(dark, resolveOneUIPaletteSource(palette, dark, 0xFF7B61FF.toInt()))
                val miuix = buildDefaultMiuixColors(dark, palette, 0xFF7B61FF.toInt())
                assertNotEquals(Color.Transparent, md3.primary)
                assertNotEquals(Color.Transparent, oneUi.primary)
                assertEquals(md3.primary, miuix.primary)
            }
        }
    }
}
