package app.acloudroid.qwq.ui.oobe

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PhotoAlbum
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.theme.UiStyle

/**
 * Interactive, live-morphing miniature preview of AClouDroid's gallery + navigation chrome.
 *
 * Geometry, corner radii, surface colors, and floating glass capsule bar all animate smoothly
 * with spring physics whenever [uiStyle], [floatingNavBar], [blurEnabled], or the active
 * [MaterialTheme.colorScheme] changes — letting the layout explain the styles visually.
 */
@Composable
fun ThemeLivePreviewCard(
    uiStyle: UiStyle,
    floatingNavBar: Boolean,
    blurEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val supportsFloating = uiStyle == UiStyle.MIUIX || uiStyle == UiStyle.ONE_UI
    val isFloatingNow = supportsFloating && floatingNavBar

    // Non-bouncy springs + non-negative clamps prevent Dp overshoot below 0.dp when rapidly
    // toggling floating nav bar on/off (avoids `IllegalArgumentException: Padding must be non-negative`).
    val outerCorner by animateDpAsState(
        targetValue = when (uiStyle) {
            UiStyle.MATERIAL -> 20.dp
            UiStyle.MIUIX -> 24.dp
            UiStyle.ONE_UI -> 28.dp
            UiStyle.MATERIAL1 -> 2.dp
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 400f),
        label = "previewOuterCorner"
    )
    val tileCorner by animateDpAsState(
        targetValue = when (uiStyle) {
            UiStyle.MATERIAL -> 10.dp
            UiStyle.MIUIX -> 12.dp
            UiStyle.ONE_UI -> 16.dp
            UiStyle.MATERIAL1 -> 2.dp
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 400f),
        label = "previewTileCorner"
    )
    val navCorner by animateDpAsState(
        targetValue = if (isFloatingNow) 24.dp else 0.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
        label = "previewNavCorner"
    )
    val navHorizontalInset by animateDpAsState(
        targetValue = if (isFloatingNow) 22.dp else 0.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
        label = "previewNavInset"
    )
    val navBottomInset by animateDpAsState(
        targetValue = if (isFloatingNow) 10.dp else 0.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
        label = "previewNavBottom"
    )

    val bgColor by animateColorAsState(
        targetValue = scheme.surfaceContainerLow,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "previewBg"
    )
    val cardColor by animateColorAsState(
        targetValue = scheme.surfaceContainerHigh,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "previewCard"
    )
    val primaryColor by animateColorAsState(
        targetValue = scheme.primary,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "previewPrimary"
    )
    val primaryContainerColor by animateColorAsState(
        targetValue = scheme.primaryContainer,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "previewPrimaryContainer"
    )
    val tertiaryContainerColor by animateColorAsState(
        targetValue = scheme.tertiaryContainer,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "previewTertiaryContainer"
    )
    val secondaryContainerColor by animateColorAsState(
        targetValue = scheme.secondaryContainer,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "previewSecondaryContainer"
    )

    val infinite = rememberInfiniteTransition(label = "previewShimmer")
    val shimmerX by infinite.animateFloat(
        initialValue = -0.3f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3_400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerX"
    )
    val activePillPulse by infinite.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pillPulse"
    )

    val outerShape = RoundedCornerShape(outerCorner.coerceAtLeast(0.dp))
    val mascotHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val mascotStreak = remember { app.acloudroid.qwq.ui.easteregg.TapStreakTracker(windowMs = 2_500L) }
    var showAndroidCloudMascot by remember { mutableStateOf(false) }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .height(176.dp)
                .clip(outerShape)
                .background(bgColor)
                .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), outerShape)
                .clickable(
                    interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null
                ) {
                    if (mascotStreak.recordTap() >= 5) {
                        mascotHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        showAndroidCloudMascot = !showAndroidCloudMascot
                        mascotStreak.reset()
                    }
                }
        ) {
            app.acloudroid.qwq.ui.easteregg.AndroidCloudMascotBadge(
                visible = showAndroidCloudMascot,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .zIndex(10f)
            )
            // Miniature header + photo mosaic (fixed tile height prevents overflow on wide layouts)
            val isM1Preview = uiStyle == UiStyle.MATERIAL1
            val previewHeaderBg by animateColorAsState(
                targetValue = if (isM1Preview) primaryColor else Color.Transparent,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "previewM1HeaderBg"
            )
            val previewHeaderFg by animateColorAsState(
                targetValue = if (isM1Preview) scheme.onPrimary else scheme.onSurface,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "previewM1HeaderFg"
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 52.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(previewHeaderBg)
                        .padding(horizontal = 16.dp, vertical = if (isM1Preview) 9.dp else 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.nav_photos),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = previewHeaderFg
                        )
                        Box(
                            modifier = Modifier
                                .clip(if (isM1Preview) RoundedCornerShape(2.dp) else CircleShape)
                                .background(
                                    if (isM1Preview) previewHeaderFg.copy(alpha = 0.22f)
                                    else primaryContainerColor
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(uiStyle.labelRes),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isM1Preview) previewHeaderFg else scheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(listOf(primaryColor, scheme.tertiary))
                            )
                    )
                }

                Spacer(Modifier.height(8.dp))

                // 4-column miniature photo mosaic strictly bounded to available height
                val tileColors = listOf(
                    primaryContainerColor,
                    secondaryContainerColor,
                    tertiaryContainerColor,
                    cardColor
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tileColors.forEachIndexed { idx, tint ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .clip(RoundedCornerShape(tileCorner.coerceAtLeast(0.dp)))
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            tint,
                                            tint.copy(alpha = 0.65f)
                                        )
                                    )
                                )
                        ) {
                            if (idx == 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(5.dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(primaryColor)
                                )
                            }
                        }
                    }
                }
            }

            // Miniature bottom bar (morphs smoothly between floating glass capsule and docked bar)
            val glassActive = supportsFloating && blurEnabled
            val safeNavCorner = navCorner.coerceAtLeast(0.dp)
            val safeNavHorizontal = navHorizontalInset.coerceAtLeast(0.dp)
            val safeNavBottom = navBottomInset.coerceAtLeast(0.dp)
            val navShape = RoundedCornerShape(safeNavCorner)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = safeNavHorizontal, vertical = safeNavBottom)
                    .height(44.dp)
                    .clip(navShape)
                    .background(
                        if (glassActive) {
                            scheme.surfaceContainerHigh.copy(alpha = 0.78f)
                        } else {
                            scheme.surfaceContainerHigh
                        }
                    )
                    .then(
                        if (isFloatingNow) {
                            Modifier.border(
                                width = 1.dp,
                                color = if (glassActive) {
                                    scheme.onSurface.copy(alpha = 0.14f)
                                } else {
                                    scheme.outlineVariant.copy(alpha = 0.5f)
                                },
                                shape = navShape
                            )
                        } else {
                            Modifier
                        }
                    )
            ) {
                if (glassActive && isFloatingNow) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val x = size.width * shimmerX
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.14f),
                                    Color.Transparent
                                ),
                                start = Offset(x - size.width * 0.25f, 0f),
                                end = Offset(x + size.width * 0.25f, size.height)
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val icons = listOf(
                        Icons.Rounded.Photo,
                        Icons.Rounded.PhotoAlbum,
                        Icons.Rounded.Folder
                    )
                    icons.forEachIndexed { idx, icon ->
                        val active = idx == 0
                        Box(
                            modifier = Modifier
                                .graphicsLayer {
                                    if (active) {
                                        scaleX = activePillPulse
                                        scaleY = activePillPulse
                                    }
                                }
                                .clip(CircleShape)
                                .background(
                                    if (active) primaryContainerColor else Color.Transparent
                                )
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (active) primaryColor else scheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tactile visual card for selecting one of the three native design languages.
 */
@Composable
fun UiStyleOptionCard(
    style: UiStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "styleCardScale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.outlineVariant.copy(alpha = 0.55f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "styleCardBorder"
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            scheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            scheme.surfaceContainerHigh.copy(alpha = 0.7f)
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "styleCardBg"
    )
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bgColor)
            .border(width = if (selected) 2.dp else 1.dp, color = borderColor, shape = shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Geometric style glyph representing corner language + bottom bar style
            StyleSilhouette(style = style, active = selected)

            Text(
                text = when (style) {
                    UiStyle.MATERIAL -> "Material 3"
                    UiStyle.MIUIX -> "Miuix"
                    UiStyle.ONE_UI -> "One UI"
                    UiStyle.MATERIAL1 -> "Material 1"
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) scheme.primary else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = selected,
            enter = scaleIn(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            ) + fadeIn(),
            exit = scaleOut() + fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd)
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(scheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@Composable
private fun StyleSilhouette(
    style: UiStyle,
    active: Boolean
) {
    val scheme = MaterialTheme.colorScheme
    val frameCorner = when (style) {
        UiStyle.MATERIAL -> 8.dp
        UiStyle.MIUIX -> 11.dp
        UiStyle.ONE_UI -> 14.dp
        UiStyle.MATERIAL1 -> 2.dp
    }
    val barColor = if (active) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.55f)
    val blockColor = if (active) scheme.primary.copy(alpha = 0.25f) else scheme.outlineVariant.copy(alpha = 0.55f)

    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 38.dp)
            .clip(RoundedCornerShape(frameCorner))
            .background(scheme.surface)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(frameCorner))
            .padding(5.dp)
    ) {
        when (style) {
            UiStyle.MATERIAL -> {
                // Classic top-left title bar + 2 blocks + docked bottom bar
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(
                        Modifier
                            .width(18.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(barColor)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(blockColor)
                        )
                        Box(
                            Modifier
                                .weight(1f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(blockColor)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(barColor.copy(alpha = 0.45f))
                    )
                }
            }

            UiStyle.MIUIX -> {
                // HyperOS card + floating glass capsule
                Column(
                    verticalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(16.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(blockColor)
                    )
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(26.dp)
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(barColor)
                    )
                }
            }

            UiStyle.ONE_UI -> {
                // One UI viewing top space + large rounded focus block + pill
                Column(
                    verticalArrangement = Arrangement.Bottom,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(14.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(barColor)
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(15.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(blockColor)
                    )
                }
            }

            UiStyle.MATERIAL1 -> {
                // Iconic Android 5–7 colored ActionBar + sharp 2dp paper card + circular FAB dot
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .background(barColor)
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(11.dp)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(blockColor)
                        )
                    }
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(barColor)
                    )
                }
            }
        }
    }
}
