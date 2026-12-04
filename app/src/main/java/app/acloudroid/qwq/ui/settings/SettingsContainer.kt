package app.acloudroid.qwq.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.windowsizeclass.WindowSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.data.settings.ScanFrequency
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Hosts [SettingsScreen] and coordinates system back / predictive back gestures across both
 * compact single-pane submenu navigation and wide dual-pane mode.
 *
 * - On compact screens while inside a submenu (`selectedSubmenu != null`), back pops back to the
 *   top-level settings directory instead of dismissing the entire settings overlay.
 * - On the top-level directory (or in dual-pane mode), [PredictiveBackHandler] + [BackHandler]
 *   slide and fade the settings overlay closed cleanly.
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
    windowSizeClass: WindowSizeClass? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val isCompact = windowSizeClass == null || windowSizeClass.widthSizeClass == WindowWidthSizeClass.Compact

    // Survives foldable open/close and rotation so the user stays in the active category.
    var selectedSubmenuName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedSubmenu = SettingsSubmenu.fromName(selectedSubmenuName)
    val inCompactSubmenu = isCompact && selectedSubmenu != null

    val exitProgress = remember { Animatable(0f) }
    var gestureProgress by remember { mutableStateOf<Float?>(null) }
    val drawnProgress = gestureProgress ?: exitProgress.value
    val travelPx = with(LocalDensity.current) { 96.dp.toPx() }

    val closeWithAnimation: () -> Unit = {
        scope.launch {
            val from = drawnProgress
            exitProgress.snapTo(from)
            gestureProgress = null
            exitProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(EXIT_DURATION_MS, easing = FastOutSlowInEasing)
            )
            onClose()
        }
    }

    // Close entire Settings overlay via predictive back only when NOT inside a compact submenu.
    PredictiveBackHandler(enabled = !inCompactSubmenu) { progressFlow ->
        try {
            progressFlow.collect { backEvent ->
                gestureProgress = backEvent.progress.coerceIn(0f, 1f)
            }
            closeWithAnimation()
        } catch (e: CancellationException) {
            val from = gestureProgress ?: 0f
            gestureProgress = null
            scope.launch {
                exitProgress.snapTo(from)
                exitProgress.animateTo(0f, tween(RESTORE_DURATION_MS, easing = FastOutSlowInEasing))
            }
            throw e
        }
    }

    // Fallback when predictive back is unavailable or while inside a compact submenu.
    BackHandler(enabled = true) {
        if (inCompactSubmenu) {
            selectedSubmenuName = null
        } else {
            closeWithAnimation()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = drawnProgress * travelPx
                alpha = (1f - drawnProgress).coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .background(MaterialTheme.colorScheme.background)
    ) {
        SettingsScreen(
            onBack = {
                if (inCompactSubmenu) {
                    selectedSubmenuName = null
                } else {
                    closeWithAnimation()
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
            isCompact = isCompact,
            selectedSubmenu = selectedSubmenu,
            onSelectSubmenu = { submenu -> selectedSubmenuName = submenu?.name }
        )
    }
}

private const val EXIT_DURATION_MS = 180
private const val RESTORE_DURATION_MS = 140
