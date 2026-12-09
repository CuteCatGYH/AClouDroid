package app.acloudroid.qwq.ui.oobe

import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.ui.navigation.AppDestination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OobePolicyTest {

    @Test
    fun `resolveActiveFlow shows initial OOBE once then silently skips unless replayed`() {
        // Fresh install or existing user upgrading to first OOBE release
        val initial = OobePolicy.resolveActiveFlow(
            seenVersions = emptyMap(),
            replayRequested = false
        )
        assertEquals(GuideCatalog.initialOobe, initial)
        assertEquals(6, initial?.pages?.size)
        assertEquals(GuidePage.SystemAccountSync, initial?.pageAt(3))

        // Completed once -> subsequent launches & regular upgrades silently skip
        val completedMap = mapOf(AppSettings.GUIDE_FLOW_OOBE to AppSettings.CURRENT_OOBE_VERSION)
        assertNull(
            OobePolicy.resolveActiveFlow(
                seenVersions = completedMap,
                replayRequested = false
            )
        )

        // Explicit replay from Settings always opens the OOBE flow
        assertEquals(
            GuideCatalog.initialOobe,
            OobePolicy.resolveActiveFlow(
                seenVersions = completedMap,
                replayRequested = true
            )
        )
    }

    @Test
    fun `resolveActiveFlow supports reusable post-update major feature guides`() {
        val whatsNewFlow = GuideFlowSpec(
            id = "whats_new_v2",
            version = 1,
            pages = listOf(
                GuidePage.FeatureHighlight(
                    id = "notes_native",
                    titleRes = R.string.nav_notes,
                    summaryRes = R.string.oobe_feature_notes_sub,
                    badgeText = "v2.0"
                )
            )
        )

        val oobeDone = mapOf(AppSettings.GUIDE_FLOW_OOBE to AppSettings.CURRENT_OOBE_VERSION)

        // User already saw OOBE, has not seen major update guide -> show What's New flow
        val active = OobePolicy.resolveActiveFlow(
            seenVersions = oobeDone,
            replayRequested = false,
            majorUpdateFlows = listOf(whatsNewFlow)
        )
        assertEquals(whatsNewFlow, active)

        // Once marked seen -> silently skip
        val allDone = oobeDone + ("whats_new_v2" to 1)
        assertNull(
            OobePolicy.resolveActiveFlow(
                seenVersions = allDone,
                replayRequested = false,
                majorUpdateFlows = listOf(whatsNewFlow)
            )
        )
        // Completing initial OOBE also marks registered majorUpdateFlows as seen so fresh installs
        // never get a duplicate What's New prompt immediately after onboarding.
        val markedOnInitialComplete = OobePolicy.guidesToMarkSeenOnComplete(
            completedFlow = GuideCatalog.initialOobe,
            majorUpdateFlows = listOf(whatsNewFlow)
        ).toMap()
        assertNull(
            OobePolicy.resolveActiveFlow(
                seenVersions = markedOnInitialComplete,
                replayRequested = false,
                majorUpdateFlows = listOf(whatsNewFlow)
            )
        )
    }

    @Test
    fun `index progression and bounds cover multi-page flows cleanly`() {
        val pageCount = GuideCatalog.initialOobe.pages.size
        assertEquals(6, pageCount)

        assertTrue(OobePolicy.isFirstStep(0))
        assertFalse(OobePolicy.isLastStep(0, pageCount))
        assertNull(OobePolicy.previousIndex(0))
        assertEquals(1, OobePolicy.nextIndex(0, pageCount))

        assertEquals(4, OobePolicy.previousIndex(5))
        assertTrue(OobePolicy.isLastStep(5, pageCount))
        assertNull(OobePolicy.nextIndex(5, pageCount))

        // Out-of-bounds clamping on GuideFlowSpec.pageAt
        assertEquals(GuidePage.WelcomeLanguage, GuideCatalog.initialOobe.pageAt(-2))
        assertEquals(GuidePage.ReadyAndPermissions, GuideCatalog.initialOobe.pageAt(99))
    }

    @Test
    fun `toggleDestination always keeps Photos enabled even when other modules are selected`() {
        val initial = setOf(AppDestination.Photos, AppDestination.Drive)

        // Attempting to turn off Photos while Drive is also enabled must remain blocked
        assertEquals(initial, OobePolicy.toggleDestination(initial, AppDestination.Photos))

        val added = OobePolicy.toggleDestination(initial, AppDestination.Albums)
        assertEquals(setOf(AppDestination.Photos, AppDestination.Drive, AppDestination.Albums), added)

        val removedDrive = OobePolicy.toggleDestination(initial, AppDestination.Drive)
        assertEquals(setOf(AppDestination.Photos), removedDrive)

        // Attempting to remove Photos when it is the sole item is also blocked
        assertEquals(setOf(AppDestination.Photos), OobePolicy.toggleDestination(removedDrive, AppDestination.Photos))
    }
}
