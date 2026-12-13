package app.acloudroid.qwq.ui.settings

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.data.settings.ScanFrequency
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Draw-time animation state for compact single-pane submenu push/pop and live predictive back.
 */
data class CompactSubmenuTransition(
    /** The submenu currently mounted in the foreground layer (kept alive during pop animation). */
    val displayedSubmenu: SettingsSubmenu?,
    /** 0f = dismissed (directory only), 1f = submenu fully pushed in. */
    val pushProgress: Float,
    /** Live predictive-back gesture progress (0f..1f), or null when not dragging. */
    val predictiveBackProgress: Float?,
    /** Swipe edge reported by [BackEventCompat] (EDGE_LEFT or EDGE_RIGHT). */
    val predictiveBackEdge: Int,
    /** 0f..1f continuation progress after committing a predictive-back drag. */
    val backCommitExitProgress: Float,
    /** Gesture progress captured at the moment predictive back committed. */
    val backCommitStartProgress: Float
)

/**
 * Hosts [SettingsScreen] with native-grade open/close transitions and live predictive back across
 * both compact single-pane submenu navigation and wide dual-pane mode.
 *
 * Important: never register a trailing `BackHandler(enabled = true)` after [PredictiveBackHandler];
 * AndroidX's LIFO dispatcher would let it swallow every predictive-back event.
 * [PredictiveBackHandler] already handles both Android 14+ predictive gestures and classic 3-button
 * back presses.
 */
@Composable
fun SettingsContainer(
    onClose: () -> Unit,
    settings: AppSettings,
    fullScanMessage: String?,
    isFullScanRunning: Boolean,
    onStartFullScan: () -> Unit,
    onFrequencyChanged: (ScanFrequency) -> Unit,
    onCustomIntervalChanged: (Int) -> Unit,
    onReLogin: () -> Unit = {},
    onOpenOobe: () -> Unit = {},
    onClosingStart: () -> Unit = {},
    initialSubmenu: SettingsSubmenu? = null,
    initialScrollToItem: SettingsItem? = null,
    windowSizeClass: WindowSizeClass? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val isCompact = windowSizeClass == null || windowSizeClass.widthSizeClass == WindowWidthSizeClass.Compact

    // Survives foldable open/close and rotation so the user stays in the active category.
    var selectedSubmenuName by rememberSaveable { mutableStateOf<String?>(initialSubmenu?.name) }
    val selectedSubmenu = SettingsSubmenu.fromName(selectedSubmenuName)
    val inCompactSubmenu = isCompact && selectedSubmenu != null

    // ---- Root overlay open / predictive-back / close state ----
    val enterProgress = remember { Animatable(0f) }
    val rootExitProgress = remember { Animatable(0f) }
    var rootGestureProgress by remember { mutableStateOf<Float?>(null) }
    var rootGestureEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var rootClosingFromGesture by remember { mutableStateOf(false) }
    var rootCommitStartProgress by remember { mutableFloatStateOf(0f) }
    var isClosingRoot by remember { mutableStateOf(false) }
    var rootAnimJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 400f
            )
        )
    }

    val closeRootWithAnimation: (fromGestureProgress: Float?) -> Unit = { fromGesture ->
        if (!isClosingRoot) {
            isClosingRoot = true
            onClosingStart()
            rootAnimJob?.cancel()
            rootAnimJob = scope.launch {
                val startP = fromGesture?.coerceIn(0f, 1f) ?: 0f
                rootClosingFromGesture = startP > 0.005f
                rootCommitStartProgress = startP
                rootGestureProgress = null
                rootExitProgress.snapTo(0f)
                rootExitProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(EXIT_DURATION_MS, easing = FastOutSlowInEasing)
                )
                onClose()
            }
        }
    }

    // ---- Compact submenu push / pop / live predictive-back state ----
    var displayedCompactSubmenu by remember {
        mutableStateOf(if (isCompact) selectedSubmenu else null)
    }
    val submenuPushProgress = remember {
        Animatable(if (isCompact && selectedSubmenu != null) 1f else 0f)
    }
    var submenuGestureProgress by remember { mutableStateOf<Float?>(null) }
    var submenuGestureEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val submenuBackCommitExit = remember { Animatable(0f) }
    var submenuBackCommitStart by remember { mutableFloatStateOf(0f) }
    var isPoppingSubmenu by remember { mutableStateOf(false) }
    var submenuAnimJob by remember { mutableStateOf<Job?>(null) }

    // Keep compact transition state synchronized if the user unfolds/folds the device mid-session.
    LaunchedEffect(isCompact) {
        submenuAnimJob?.cancel()
        submenuGestureProgress = null
        isPoppingSubmenu = false
        submenuBackCommitExit.snapTo(0f)
        submenuBackCommitStart = 0f
        if (isCompact && selectedSubmenu != null) {
            displayedCompactSubmenu = selectedSubmenu
            submenuPushProgress.snapTo(1f)
        } else {
            displayedCompactSubmenu = null
            submenuPushProgress.snapTo(0f)
        }
    }

    val openCompactSubmenu: (SettingsSubmenu) -> Unit = { target ->
        submenuAnimJob?.cancel()
        isPoppingSubmenu = false
        submenuGestureProgress = null
        submenuBackCommitStart = 0f
        selectedSubmenuName = target.name
        displayedCompactSubmenu = target
        submenuAnimJob = scope.launch {
            submenuBackCommitExit.snapTo(0f)
            submenuPushProgress.snapTo(0f)
            submenuPushProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 400f
                )
            )
        }
    }

    val popCompactSubmenu: (fromGestureProgress: Float?) -> Unit = { fromGesture ->
        if (!isPoppingSubmenu && displayedCompactSubmenu != null) {
            isPoppingSubmenu = true
            submenuAnimJob?.cancel()
            val startP = fromGesture?.coerceIn(0f, 1f) ?: 0f
            submenuGestureProgress = null
            submenuAnimJob = scope.launch {
                if (startP > 0.005f) {
                    submenuBackCommitStart = startP
                    submenuBackCommitExit.snapTo(0f)
                    submenuBackCommitExit.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(SUBMENU_EXIT_DURATION_MS, easing = FastOutSlowInEasing)
                    )
                } else {
                    submenuPushProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(SUBMENU_POP_DURATION_MS, easing = FastOutSlowInEasing)
                    )
                }
                selectedSubmenuName = null
                displayedCompactSubmenu = null
                submenuBackCommitStart = 0f
                submenuBackCommitExit.snapTo(0f)
                submenuPushProgress.snapTo(0f)
                isPoppingSubmenu = false
            }
        }
    }

    // 1) Root Settings predictive back (active on top-level directory and wide dual-pane mode).
    PredictiveBackHandler(enabled = !inCompactSubmenu && !isClosingRoot) { progressFlow ->
        var lastProgress = 0f
        try {
            progressFlow.collect { backEvent ->
                lastProgress = backEvent.progress.coerceIn(0f, 1f)
                rootGestureEdge = backEvent.swipeEdge
                rootGestureProgress = lastProgress
            }
            closeRootWithAnimation(lastProgress)
        } catch (e: CancellationException) {
            val from = rootGestureProgress ?: lastProgress
            rootAnimJob?.cancel()
            rootAnimJob = scope.launch {
                val restoreAnim = Animatable(from)
                restoreAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 480f
                    )
                ) {
                    rootGestureProgress = value
                }
                rootGestureProgress = null
            }
            throw e
        }
    }

    // 2) Compact submenu predictive back (active only when inside a submenu on compact width).
    PredictiveBackHandler(enabled = inCompactSubmenu && !isPoppingSubmenu) { progressFlow ->
        var lastProgress = 0f
        try {
            progressFlow.collect { backEvent ->
                lastProgress = backEvent.progress.coerceIn(0f, 1f)
                submenuGestureEdge = backEvent.swipeEdge
                submenuGestureProgress = lastProgress
            }
            popCompactSubmenu(lastProgress)
        } catch (e: CancellationException) {
            val from = submenuGestureProgress ?: lastProgress
            submenuAnimJob?.cancel()
            submenuAnimJob = scope.launch {
                val restoreAnim = Animatable(from)
                restoreAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = 480f
                    )
                ) {
                    submenuGestureProgress = value
                }
                submenuGestureProgress = null
            }
            throw e
        }
    }

    val enterSlidePx = with(density) { 48.dp.toPx() }
    val exitSlidePx = with(density) { 72.dp.toPx() }
    val gestureShiftPx = with(density) { 28.dp.toPx() }
    val maxCornerPx = with(density) { 28.dp.toPx() }
    val enterCornerPx = with(density) { 20.dp.toPx() }
    val maxShadowPx = with(density) { 18.dp.toPx() }

    val openT = enterProgress.value.coerceIn(0f, 1f)
    val gestureP = rootGestureProgress?.coerceIn(0f, 1f)
    val exitT = rootExitProgress.value.coerceIn(0f, 1f)
    val edgeSign = if (rootGestureEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f

    val scrimAlpha = when {
        isClosingRoot -> {
            val base = if (rootClosingFromGesture) 1f - rootCommitStartProgress else 1f
            0.24f * base * (1f - exitT)
        }
        gestureP != null -> 0.24f * (1f - gestureP)
        else -> 0.24f * openT
    }.coerceIn(0f, 0.24f)

    val compactTransition = CompactSubmenuTransition(
        displayedSubmenu = if (isCompact) displayedCompactSubmenu else null,
        pushProgress = submenuPushProgress.value.coerceIn(0f, 1f),
        predictiveBackProgress = submenuGestureProgress?.coerceIn(0f, 1f),
        predictiveBackEdge = submenuGestureEdge,
        backCommitExitProgress = submenuBackCommitExit.value.coerceIn(0f, 1f),
        backCommitStartProgress = submenuBackCommitStart
    )

    Box(modifier = modifier.fillMaxSize()) {
        // Subtle dimming veil behind Settings so the home screen gently recedes during transitions.
        if (scrimAlpha > 0.002f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    transformOrigin = TransformOrigin.Center
                    when {
                        isClosingRoot && rootClosingFromGesture -> {
                            val startScale = lerp(1f, 0.88f, rootCommitStartProgress)
                            val startTx = edgeSign * rootCommitStartProgress * gestureShiftPx
                            val startCorner = lerp(0f, maxCornerPx, rootCommitStartProgress)
                            val s = lerp(startScale, 0.83f, exitT)
                            scaleX = s
                            scaleY = s
                            translationX = startTx + edgeSign * exitSlidePx * exitT
                            alpha = (1f - exitT).coerceIn(0f, 1f)
                            val corner = startCorner.coerceAtLeast(enterCornerPx)
                            clip = true
                            shape = RoundedCornerShape(corner)
                            shadowElevation = maxShadowPx * (1f - exitT)
                        }

                        isClosingRoot -> {
                            val s = lerp(1f, 0.95f, exitT)
                            scaleX = s
                            scaleY = s
                            translationX = exitSlidePx * exitT
                            alpha = (1f - exitT).coerceIn(0f, 1f)
                            val corner = enterCornerPx * exitT
                            clip = corner > 0.5f
                            if (clip) shape = RoundedCornerShape(corner)
                            shadowElevation = maxShadowPx * 0.5f * (1f - exitT)
                        }

                        gestureP != null -> {
                            val s = lerp(1f, 0.88f, gestureP)
                            scaleX = s
                            scaleY = s
                            translationX = edgeSign * gestureP * gestureShiftPx
                            alpha = 1f
                            val corner = lerp(0f, maxCornerPx, gestureP)
                            clip = corner > 0.5f
                            if (clip) shape = RoundedCornerShape(corner)
                            shadowElevation = maxShadowPx * gestureP
                        }

                        openT < 0.999f -> {
                            val s = lerp(0.96f, 1f, openT)
                            scaleX = s
                            scaleY = s
                            translationX = (1f - openT) * enterSlidePx
                            alpha = (openT * 1.45f).coerceIn(0f, 1f)
                            val corner = (1f - openT) * enterCornerPx
                            clip = corner > 0.5f
                            if (clip) shape = RoundedCornerShape(corner)
                            shadowElevation = maxShadowPx * 0.45f * (1f - openT)
                        }

                        else -> {
                            scaleX = 1f
                            scaleY = 1f
                            translationX = 0f
                            alpha = 1f
                            clip = false
                            shadowElevation = 0f
                        }
                    }
                }
                .background(MaterialTheme.colorScheme.background)
        ) {
            SettingsScreen(
                onBack = {
                    if (inCompactSubmenu) {
                        popCompactSubmenu(null)
                    } else {
                        closeRootWithAnimation(null)
                    }
                },
                settings = settings,
                fullScanMessage = fullScanMessage,
                isFullScanRunning = isFullScanRunning,
                onStartFullScan = onStartFullScan,
                onFrequencyChanged = onFrequencyChanged,
                onCustomIntervalChanged = onCustomIntervalChanged,
                onReLogin = {
                    onClose()
                    onReLogin()
                },
                onOpenOobe = onOpenOobe,
                isCompact = isCompact,
                selectedSubmenu = selectedSubmenu,
                onSelectSubmenu = { submenu ->
                    if (isCompact) {
                        if (submenu != null) {
                            openCompactSubmenu(submenu)
                        } else {
                            popCompactSubmenu(null)
                        }
                    } else {
                        selectedSubmenuName = submenu?.name
                    }
                },
                compactTransition = compactTransition,
                scrollToItem = initialScrollToItem
            )
        }
    }
}

private const val EXIT_DURATION_MS = 200
private const val SUBMENU_EXIT_DURATION_MS = 190
private const val SUBMENU_POP_DURATION_MS = 220
