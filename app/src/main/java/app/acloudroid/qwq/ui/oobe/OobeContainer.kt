package app.acloudroid.qwq.ui.oobe

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppTextActionButton
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Reusable full-screen animated guide shell supporting both initial OOBE and future major-update
 * "What's New" feature walkthroughs defined via [GuideFlowSpec].
 *
 * State ([stepIndex]) is hoisted above `IClouDroidTheme` in `MainActivity` so live design-language
 * switching (Material 3 / Miuix / One UI) and language recreation never reset the user's progress.
 */
@Composable
fun OobeContainer(
    flow: GuideFlowSpec,
    stepIndex: Int,
    onStepIndexChange: (Int) -> Unit,
    settings: AppSettings,
    isLoggedIn: Boolean,
    isReplayMode: Boolean,
    isChinaMainland: Boolean,
    onRegionSelected: (Boolean) -> Unit,
    onComplete: () -> Unit,
    onRequestEnterDemoMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val pageCount = flow.pages.size
    val safeIndex = stepIndex.coerceIn(0, pageCount - 1)
    val currentPage = flow.pageAt(safeIndex)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // Container entrance & graceful dismissal animation
    val enterProgress = remember { Animatable(0f) }
    val exitProgress = remember { Animatable(0f) }
    var isClosing by remember { mutableStateOf(false) }
    var gestureProgress by remember { mutableStateOf<Float?>(null) }
    var gestureEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var closingFromGesture by remember { mutableStateOf(false) }
    var commitStartProgress by remember { mutableFloatStateOf(0f) }
    var animJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 380f
            )
        )
    }

    val finishWithAnimation: (fromGesture: Float?) -> Unit = { fromGesture ->
        if (!isClosing) {
            isClosing = true
            animJob?.cancel()
            animJob = scope.launch {
                val startP = fromGesture?.coerceIn(0f, 1f) ?: 0f
                closingFromGesture = startP > 0.005f
                commitStartProgress = startP
                gestureProgress = null
                exitProgress.snapTo(0f)
                exitProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                )
                onComplete()
            }
        }
    }

    val isFirst = OobePolicy.isFirstStep(safeIndex)
    val isLast = OobePolicy.isLastStep(safeIndex, pageCount)

    // Intercept back when moving back a step OR when closing replay / dismissible update mode.
    val canDismissOnFirstStep = isReplayMode || flow.id != AppSettings.GUIDE_FLOW_OOBE
    val handleBackEnabled = !isClosing && (!isFirst || canDismissOnFirstStep)
    PredictiveBackHandler(enabled = handleBackEnabled) { progressFlow ->
        var lastProgress = 0f
        try {
            progressFlow.collect { backEvent ->
                lastProgress = backEvent.progress.coerceIn(0f, 1f)
                gestureEdge = backEvent.swipeEdge
                gestureProgress = lastProgress
            }
            val prev = OobePolicy.previousIndex(safeIndex)
            if (prev != null) {
                gestureProgress = null
                onStepIndexChange(prev)
            } else if (canDismissOnFirstStep) {
                finishWithAnimation(lastProgress)
            }
        } catch (e: CancellationException) {
            val from = gestureProgress ?: lastProgress
            animJob?.cancel()
            animJob = scope.launch {
                val restore = Animatable(from)
                restore.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 460f
                    )
                ) {
                    gestureProgress = value
                }
                gestureProgress = null
            }
            throw e
        }
    }

    val openT = enterProgress.value.coerceIn(0f, 1f)
    val exitT = exitProgress.value.coerceIn(0f, 1f)
    val dragP = gestureProgress?.coerceIn(0f, 1f)
    val edgeSign = if (gestureEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
    val maxCornerPx = with(density) { 28.dp.toPx() }
    val gestureShiftPx = with(density) { 26.dp.toPx() }
    val exitSlidePx = with(density) { 64.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                transformOrigin = TransformOrigin.Center
                when {
                    isClosing && closingFromGesture -> {
                        val s = lerp(lerp(1f, 0.90f, commitStartProgress), 0.85f, exitT)
                        scaleX = s
                        scaleY = s
                        translationX = edgeSign * (commitStartProgress * gestureShiftPx + exitSlidePx * exitT)
                        alpha = (1f - exitT).coerceIn(0f, 1f)
                        clip = true
                        shape = RoundedCornerShape(
                            lerp(0f, maxCornerPx, commitStartProgress).coerceAtLeast(maxCornerPx * 0.6f)
                        )
                    }

                    isClosing -> {
                        val s = lerp(1f, 0.96f, exitT)
                        scaleX = s
                        scaleY = s
                        alpha = (1f - exitT).coerceIn(0f, 1f)
                    }

                    dragP != null && isFirst && canDismissOnFirstStep -> {
                        val s = lerp(1f, 0.90f, dragP)
                        scaleX = s
                        scaleY = s
                        translationX = edgeSign * dragP * gestureShiftPx
                        val corner = lerp(0f, maxCornerPx, dragP)
                        clip = corner > 0.5f
                        if (clip) shape = RoundedCornerShape(corner)
                    }

                    dragP != null -> {
                        val s = lerp(1f, 0.965f, dragP)
                        scaleX = s
                        scaleY = s
                        translationX = edgeSign * dragP * gestureShiftPx * 0.7f
                    }

                    openT < 0.999f -> {
                        val s = lerp(0.96f, 1f, openT)
                        scaleX = s
                        scaleY = s
                        alpha = (openT * 1.4f).coerceIn(0f, 1f)
                    }
                }
            }
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Living aurora glow shifting smoothly per page anchors
        OobeAmbientBackdrop(anchors = currentPage.glowAnchors)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            // `widthIn` MUST precede `fillMaxSize` in Compose; otherwise `fillMaxSize` locks width
            // to the full tablet viewport before `widthIn` can clamp it.
            Column(
                modifier = Modifier
                    .widthIn(max = 920.dp)
                    .fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top bar: elastic step indicator + Skip / Close action
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (pageCount > 1) {
                        OobeStepIndicator(
                            pageCount = pageCount,
                            currentIndex = safeIndex,
                            onSelectIndex = { targetIdx -> onStepIndexChange(targetIdx) }
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    if (flow.allowSkip || isReplayMode) {
                        AppTextActionButton(
                            text = stringResource(
                                if (isReplayMode) R.string.action_close else R.string.oobe_action_skip
                            ),
                            onClick = { finishWithAnimation(null) }
                        )
                    }
                }

                // Direction-aware spring shared-axis page stage
                AnimatedContent(
                    targetState = safeIndex,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    transitionSpec = {
                        val forward = targetState >= initialState
                        val enterSlide = slideInHorizontally(
                            animationSpec = spring(
                                dampingRatio = 0.82f,
                                stiffness = 360f
                            ),
                            initialOffsetX = { fullWidth ->
                                if (forward) (fullWidth * 0.24f).toInt() else -(fullWidth * 0.24f).toInt()
                            }
                        )
                        val exitSlide = slideOutHorizontally(
                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                            targetOffsetX = { fullWidth ->
                                if (forward) -(fullWidth * 0.16f).toInt() else (fullWidth * 0.16f).toInt()
                            }
                        )
                        (enterSlide + fadeIn(tween(240)) + scaleIn(
                            initialScale = 0.96f,
                            animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f)
                        )) togetherWith (exitSlide + fadeOut(tween(160)) + scaleOut(
                            targetScale = 0.97f,
                            animationSpec = tween(180)
                        ))
                    },
                    label = "guidePageContent"
                ) { index ->
                    when (val page = flow.pageAt(index)) {
                        GuidePage.WelcomeLanguage -> OobeWelcomePage(settings = settings)
                        GuidePage.Appearance -> OobeAppearancePage(settings = settings)
                        GuidePage.WorkspaceModules -> OobeFeaturesPage(settings = settings)
                        GuidePage.SystemAccountSync -> OobeSystemAccountSyncPage(
                            settings = settings,
                            isLoggedIn = isLoggedIn
                        )
                        GuidePage.SystemIntegration -> OobeSystemIntegrationPage()
                        GuidePage.ReadyAndPermissions -> OobeReadyPage(
                            isLoggedIn = isLoggedIn,
                            isChinaMainland = isChinaMainland,
                            onRegionSelected = onRegionSelected,
                            onRequestEnterDemoMode = onRequestEnterDemoMode
                        )
                        is GuidePage.FeatureHighlight -> OobeFeatureHighlightPage(page = page)
                    }
                }

                // Bottom action dock (clamped cleanly so tablet buttons don't stretch edge-to-edge)
                Row(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AnimatedVisibility(
                        visible = !isFirst,
                        enter = fadeIn(tween(200)) + slideInHorizontally(
                            animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
                            initialOffsetX = { -it / 2 }
                        ),
                        exit = fadeOut(tween(150)) + slideOutHorizontally(
                            targetOffsetX = { -it / 2 }
                        )
                    ) {
                        AppSecondaryButton(
                            onClick = {
                                OobePolicy.previousIndex(safeIndex)?.let { prev ->
                                    onStepIndexChange(prev)
                                }
                            },
                            insideMargin = androidx.compose.foundation.layout.PaddingValues(
                                horizontal = 18.dp,
                                vertical = 14.dp
                            )
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.oobe_action_back),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    val primaryLabel = when {
                        isLast && isReplayMode -> stringResource(R.string.oobe_action_done)
                        isLast && isLoggedIn -> stringResource(R.string.oobe_action_enter_app)
                        isLast && !isLoggedIn -> stringResource(R.string.oobe_action_go_login)
                        isFirst -> stringResource(flow.firstStepCtaRes)
                        else -> stringResource(R.string.oobe_action_next)
                    }

                    AppPrimaryButton(
                        onClick = {
                            val next = OobePolicy.nextIndex(safeIndex, pageCount)
                            if (next != null) {
                                onStepIndexChange(next)
                            } else {
                                finishWithAnimation(null)
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        AnimatedContent(
                            targetState = primaryLabel to isLast,
                            transitionSpec = {
                                (fadeIn(tween(180)) + scaleIn(initialScale = 0.94f)) togetherWith
                                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.94f))
                            },
                            label = "oobePrimaryBtnLabel"
                        ) { (label, lastStep) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = label,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    imageVector = if (lastStep) {
                                        Icons.Rounded.Check
                                    } else {
                                        Icons.AutoMirrored.Rounded.ArrowForward
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
