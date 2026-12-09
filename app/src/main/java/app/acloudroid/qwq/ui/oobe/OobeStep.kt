package app.acloudroid.qwq.ui.oobe

import androidx.annotation.StringRes
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.ui.navigation.AppDestination

/**
 * Reusable page descriptor for any multi-step guide flow rendered by [OobeContainer].
 *
 * Adding a post-update "What's New" guide in a future release only requires defining a new
 * [GuideFlowSpec] with [FeatureHighlight] (or custom) pages and registering it in [GuideCatalog]
 * — without modifying the container, animations, or back-navigation shell.
 */
sealed interface GuidePage {
    /** Stable key used for Compose `AnimatedContent` and staggered entrance animations. */
    val id: String

    /** Normalized focal anchors `(ax, ay, bx, by)` for the ambient aurora glow backdrop. */
    val glowAnchors: GlowAnchors

    data object WelcomeLanguage : GuidePage {
        override val id: String = "welcome_language"
        override val glowAnchors = GlowAnchors(0.22f, 0.18f, 0.82f, 0.58f)
    }

    data object Appearance : GuidePage {
        override val id: String = "appearance"
        override val glowAnchors = GlowAnchors(0.78f, 0.15f, 0.18f, 0.72f)
    }

    data object WorkspaceModules : GuidePage {
        override val id: String = "workspace_modules"
        override val glowAnchors = GlowAnchors(0.28f, 0.24f, 0.84f, 0.76f)
    }

    data object SystemAccountSync : GuidePage {
        override val id: String = "system_account_sync"
        override val glowAnchors = GlowAnchors(0.66f, 0.20f, 0.22f, 0.78f)
    }

    data object SystemIntegration : GuidePage {
        override val id: String = "system_integration"
        override val glowAnchors = GlowAnchors(0.74f, 0.26f, 0.24f, 0.80f)
    }

    data object ReadyAndPermissions : GuidePage {
        override val id: String = "ready_and_permissions"
        override val glowAnchors = GlowAnchors(0.50f, 0.20f, 0.20f, 0.82f)
    }

    /**
     * Generic highlight page intended for future major-update "What's New" flows.
     */
    data class FeatureHighlight(
        override val id: String,
        @get:StringRes val titleRes: Int,
        @get:StringRes val summaryRes: Int,
        val badgeText: String? = null,
        override val glowAnchors: GlowAnchors = GlowAnchors(0.50f, 0.22f, 0.80f, 0.76f)
    ) : GuidePage
}

data class GlowAnchors(
    val ax: Float,
    val ay: Float,
    val bx: Float,
    val by: Float
)

/**
 * Declarative specification of one guide flow (initial OOBE, replay, or future major-update guide).
 */
data class GuideFlowSpec(
    val id: String,
    val version: Int,
    val pages: List<GuidePage>,
    val allowSkip: Boolean = true,
    @get:StringRes val firstStepCtaRes: Int = R.string.oobe_action_start
) {
    init {
        require(pages.isNotEmpty()) { "GuideFlowSpec($id) must contain at least one page" }
    }

    fun pageAt(index: Int): GuidePage = pages[index.coerceIn(0, pages.lastIndex)]
}

/**
 * Central registry of built-in guide flows.
 *
 * Future major releases can append a new [GuideFlowSpec] to [majorUpdateFlows] with an
 * incremented `version`; [OobePolicy.resolveActiveFlow] will automatically present it once to
 * users who already finished the initial OOBE without re-running onboarding steps.
 */
object GuideCatalog {

    val initialOobe: GuideFlowSpec = GuideFlowSpec(
        id = AppSettings.GUIDE_FLOW_OOBE,
        version = AppSettings.CURRENT_OOBE_VERSION,
        pages = listOf(
            GuidePage.WelcomeLanguage,
            GuidePage.Appearance,
            GuidePage.WorkspaceModules,
            GuidePage.SystemAccountSync,
            GuidePage.SystemIntegration,
            GuidePage.ReadyAndPermissions
        ),
        allowSkip = true,
        firstStepCtaRes = R.string.oobe_action_start
    )

    /**
     * Optional post-update feature walkthroughs for future major releases.
     * Kept empty for v1; add entries here when shipping a major feature update.
     */
    val majorUpdateFlows: List<GuideFlowSpec> = emptyList()
}

/**
 * Pure, JVM-testable flow selection, step progression & workspace guard rules.
 */
object OobePolicy {

    /**
     * Resolves which [GuideFlowSpec] (if any) should be shown on launch:
     * 1. Explicit replay from Settings always opens [GuideCatalog.initialOobe].
     * 2. If initial OOBE has never been completed (`seenVersion < initialOobe.version`), show it
     *    (covers both fresh installs and existing users upgrading to the first OOBE release).
     * 3. Otherwise, check [majorUpdateFlows] in order and show the first unseen major-update guide.
     * 4. If all flows are already seen, return `null` (silently skip).
     */
    fun resolveActiveFlow(
        seenVersions: Map<String, Int>,
        replayRequested: Boolean,
        oobeFlow: GuideFlowSpec = GuideCatalog.initialOobe,
        majorUpdateFlows: List<GuideFlowSpec> = GuideCatalog.majorUpdateFlows
    ): GuideFlowSpec? {
        if (replayRequested) return oobeFlow

        val seenOobeVersion = seenVersions[oobeFlow.id] ?: 0
        if (seenOobeVersion < oobeFlow.version) {
            return oobeFlow
        }

        return majorUpdateFlows.firstOrNull { flow ->
            (seenVersions[flow.id] ?: 0) < flow.version
        }
    }

    /**
     * Returns all `(flowId, version)` pairs to mark as seen when [completedFlow] finishes.
     * Completing the full initial OOBE also marks all currently registered [majorUpdateFlows] as
     * seen so fresh installs never see a redundant "What's New" prompt immediately afterwards.
     */
    fun guidesToMarkSeenOnComplete(
        completedFlow: GuideFlowSpec,
        majorUpdateFlows: List<GuideFlowSpec> = GuideCatalog.majorUpdateFlows
    ): List<Pair<String, Int>> {
        val entries = mutableListOf(completedFlow.id to completedFlow.version)
        if (completedFlow.id == AppSettings.GUIDE_FLOW_OOBE) {
            majorUpdateFlows.forEach { updateFlow ->
                entries += updateFlow.id to updateFlow.version
            }
        }
        return entries
    }

    fun nextIndex(currentIndex: Int, pageCount: Int): Int? {
        val next = currentIndex + 1
        return if (next in 0 until pageCount) next else null
    }

    fun previousIndex(currentIndex: Int): Int? {
        val prev = currentIndex - 1
        return if (prev >= 0) prev else null
    }

    fun isFirstStep(index: Int): Boolean = index <= 0

    fun isLastStep(index: Int, pageCount: Int): Boolean = index >= pageCount - 1

    /**
     * Toggles [target] inside the selected bottom-bar destinations while preserving the invariant
     * that [AppDestination.Photos] (which hosts the Account & Settings entry) always stays enabled.
     */
    fun toggleDestination(
        current: Set<AppDestination>,
        target: AppDestination
    ): Set<AppDestination> {
        val base = current + AppDestination.Photos
        if (target == AppDestination.Photos) return base
        return if (target in base) {
            base - target
        } else {
            base + target
        }
    }
}
