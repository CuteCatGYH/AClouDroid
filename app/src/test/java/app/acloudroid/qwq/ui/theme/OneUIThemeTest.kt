package app.acloudroid.qwq.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class OneUIThemeTest {

    @Test
    fun `light scheme preserves alabaster canvas pure white focus cards and Samsung blue`() {
        val scheme = buildOneUIColorScheme(darkTheme = false, dynamicSource = null)
        assertEquals(OneUITokens.LightCanvas, scheme.background)
        assertEquals(OneUITokens.LightCanvas, scheme.surface)
        assertEquals(OneUITokens.LightCard, scheme.surfaceContainer)
        assertEquals(OneUITokens.LightPrimary, scheme.primary)
        assertEquals(Color.Transparent, scheme.surfaceTint)
        assertNotEquals(scheme.surface, scheme.surfaceContainer)
    }

    @Test
    fun `dark scheme preserves AMOLED near-black canvas graphite focus cards and zero surfaceTint`() {
        val scheme = buildOneUIColorScheme(darkTheme = true, dynamicSource = null)
        assertEquals(OneUITokens.DarkCanvas, scheme.background)
        assertEquals(OneUITokens.DarkCanvas, scheme.surface)
        assertEquals(OneUITokens.DarkCard, scheme.surfaceContainer)
        assertEquals(OneUITokens.DarkPrimary, scheme.primary)
        assertEquals(Color.Transparent, scheme.surfaceTint)
        assertNotEquals(scheme.surface, scheme.surfaceContainer)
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
}
