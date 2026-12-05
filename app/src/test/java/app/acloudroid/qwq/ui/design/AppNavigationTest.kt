package app.acloudroid.qwq.ui.design

import org.junit.Assert.assertEquals
import org.junit.Test

class AppNavigationTest {

    @Test
    fun `computeMiuixFloatingNavMaxWidthDp scales proportionally and stays within bounds`() {
        assertEquals(220f, computeMiuixFloatingNavMaxWidthDp(1), 0.01f)
        assertEquals(220f, computeMiuixFloatingNavMaxWidthDp(2), 0.01f)
        assertEquals(228f, computeMiuixFloatingNavMaxWidthDp(3), 0.01f)
        assertEquals(304f, computeMiuixFloatingNavMaxWidthDp(4), 0.01f)
        assertEquals(380f, computeMiuixFloatingNavMaxWidthDp(5), 0.01f)
        assertEquals(440f, computeMiuixFloatingNavMaxWidthDp(7), 0.01f)
    }
}
