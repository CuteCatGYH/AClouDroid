package app.acloudroid.qwq.ui.oobe

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full-bleed living aurora glow backdrop that subtly orbits and shifts position per [GlowAnchors],
 * while smoothly interpolating colors whenever the user switches theme, dark mode, or palette.
 */
@Composable
fun OobeAmbientBackdrop(
    anchors: GlowAnchors,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f

    val orbAlphaPrimary = if (isDark) 0.24f else 0.20f
    val orbAlphaSecondary = if (isDark) 0.20f else 0.16f
    val orbAlphaTertiary = if (isDark) 0.16f else 0.14f

    val colorA by animateColorAsState(
        targetValue = scheme.primary.copy(alpha = orbAlphaPrimary),
        animationSpec = spring(stiffness = Spring.StiffnessVeryLow),
        label = "oobeGlowA"
    )
    val colorB by animateColorAsState(
        targetValue = scheme.tertiary.copy(alpha = orbAlphaSecondary),
        animationSpec = spring(stiffness = Spring.StiffnessVeryLow),
        label = "oobeGlowB"
    )
    val colorC by animateColorAsState(
        targetValue = scheme.secondary.copy(alpha = orbAlphaTertiary),
        animationSpec = spring(stiffness = Spring.StiffnessVeryLow),
        label = "oobeGlowC"
    )

    val anchorAX by animateFloatAsState(
        targetValue = anchors.ax,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 90f),
        label = "anchorAX"
    )
    val anchorAY by animateFloatAsState(
        targetValue = anchors.ay,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 90f),
        label = "anchorAY"
    )
    val anchorBX by animateFloatAsState(
        targetValue = anchors.bx,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 90f),
        label = "anchorBX"
    )
    val anchorBY by animateFloatAsState(
        targetValue = anchors.by,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 90f),
        label = "anchorBY"
    )

    val infinite = rememberInfiniteTransition(label = "oobeAmbientOrbit")
    val orbitPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbitPhase"
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val minDim = size.minDimension.coerceAtLeast(1f)

        val driftX = cos(orbitPhase) * minDim * 0.06f
        val driftY = sin(orbitPhase) * minDim * 0.05f

        val centerA = Offset(w * anchorAX + driftX, h * anchorAY + driftY)
        val radiusA = minDim * 0.72f * breathe
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colorA, Color.Transparent),
                center = centerA,
                radius = radiusA
            ),
            radius = radiusA,
            center = centerA
        )

        val centerB = Offset(w * anchorBX - driftX * 0.8f, h * anchorBY - driftY * 0.9f)
        val radiusB = minDim * 0.65f * (2f - breathe)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colorB, Color.Transparent),
                center = centerB,
                radius = radiusB
            ),
            radius = radiusB,
            center = centerB
        )

        val centerC = Offset(
            w * 0.5f + sin(orbitPhase * 0.7f) * minDim * 0.14f,
            h * 0.88f + cos(orbitPhase * 0.7f) * minDim * 0.04f
        )
        val radiusC = minDim * 0.55f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colorC, Color.Transparent),
                center = centerC,
                radius = radiusC
            ),
            radius = radiusC,
            center = centerC
        )
    }
}

/**
 * Staggered spring entrance wrapper using draw-layer transforms only (`graphicsLayer`)
 * so children glide upward with a crisp, springy arrival without triggering layout relayouts.
 */
@Composable
fun OobeStaggeredItem(
    index: Int,
    modifier: Modifier = Modifier,
    stepKey: Any = Unit,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val startOffsetPx = with(density) { 26.dp.toPx() }
    val progress = remember(stepKey, index) { Animatable(0f) }

    LaunchedEffect(stepKey, index) {
        delay(index * 40L)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = 420f
            )
        )
    }

    Box(
        modifier = modifier.graphicsLayer {
            val t = progress.value
            alpha = (t * 1.35f).coerceIn(0f, 1f)
            translationY = (1f - t) * startOffsetPx
            val s = 0.96f + 0.04f * t
            scaleX = s
            scaleY = s
        }
    ) {
        content()
    }
}

/**
 * Floating emblem stage with gently levitating icon and soft expanding pulse halos.
 */
@Composable
fun OobeFloatingHeroOrb(
    modifier: Modifier = Modifier,
    orbSize: Dp = 112.dp,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    content: @Composable BoxScope.() -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "heroOrb")
    val floatY by infinite.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "heroFloatY"
    )
    val pulseA by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "heroPulseA"
    )
    val pulseB by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_800, delayMillis = 1_400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "heroPulseB"
    )

    val entryScale = remember { Animatable(0.72f) }
    LaunchedEffect(Unit) {
        launch {
            entryScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
    }

    val haloCanvasSize = orbSize * 1.55f
    Box(
        modifier = modifier.size(haloCanvasSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val baseR = size.minDimension * 0.28f
            val maxExtra = size.minDimension * 0.21f

            listOf(pulseA, pulseB).forEach { p ->
                val alpha = ((1f - p) * 0.26f).coerceIn(0f, 0.26f)
                drawCircle(
                    color = accentColor.copy(alpha = alpha),
                    radius = baseR + maxExtra * p
                )
            }
        }

        Box(
            modifier = Modifier
                .size(orbSize)
                .graphicsLayer {
                    translationY = floatY * density
                    val s = entryScale.value
                    scaleX = s
                    scaleY = s
                },
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

/**
 * Elastic morphing capsule step indicator supporting any [pageCount]. Active step expands into a
 * wide pill; tapping any indicator jumps directly to that step.
 */
@Composable
fun OobeStepIndicator(
    pageCount: Int,
    currentIndex: Int,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (index in 0 until pageCount) {
            val isSelected = index == currentIndex
            val isCompleted = index < currentIndex

            val pillWidth by animateDpAsState(
                targetValue = if (isSelected) 28.dp else 8.dp,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                label = "stepPillWidth"
            )
            val pillColor by animateColorAsState(
                targetValue = when {
                    isSelected -> scheme.primary
                    isCompleted -> scheme.primary.copy(alpha = 0.45f)
                    else -> scheme.outlineVariant
                },
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "stepPillColor"
            )

            Box(
                modifier = Modifier
                    .height(8.dp)
                    .width(pillWidth.coerceAtLeast(6.dp))
                    .clip(CircleShape)
                    .background(pillColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onSelectIndex(index) }
                    )
            )
        }
    }
}
