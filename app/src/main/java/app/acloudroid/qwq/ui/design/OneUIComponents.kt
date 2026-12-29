package app.acloudroid.qwq.ui.design

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.acloudroid.qwq.ui.theme.OneUIMotion
import app.acloudroid.qwq.ui.theme.OneUITokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Collapsing header scroll state implementing One UI's Viewing Area & Interaction Area transition.
 *
 * - `heightOffset == 0f` -> Viewing Area fully expanded (~30% screen height, centered large title).
 * - `heightOffset == heightOffsetLimit` -> collapsed into a compact `64.dp` left-aligned toolbar.
 */
@Stable
class OneUICollapsingHeaderState {
    var heightOffsetLimit by mutableFloatStateOf(0f)

    private var _heightOffset by mutableFloatStateOf(0f)
    var heightOffset: Float
        get() = _heightOffset
        set(value) {
            _heightOffset = value.coerceIn(heightOffsetLimit, 0f)
        }

    val collapsedFraction: Float
        get() = if (heightOffsetLimit < 0f) {
            (-heightOffset / -heightOffsetLimit).coerceIn(0f, 1f)
        } else {
            0f
        }

    private var snapGeneration = 0

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source == NestedScrollSource.UserInput && available.y != 0f) {
                snapGeneration++
            }
            if (available.y >= 0f || heightOffsetLimit >= 0f) return Offset.Zero
            if (source != NestedScrollSource.UserInput && collapsedFraction >= 0.999f) return Offset.Zero
            val prev = heightOffset
            heightOffset = (prev + available.y).coerceIn(heightOffsetLimit, 0f)
            val consumedY = heightOffset - prev
            return if (consumedY != 0f) Offset(0f, consumedY) else Offset.Zero
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource
        ): Offset {
            if (source == NestedScrollSource.UserInput && available.y != 0f) {
                snapGeneration++
            }
            if (source != NestedScrollSource.UserInput || available.y <= 0f || heightOffsetLimit >= 0f) {
                return Offset.Zero
            }
            val prev = heightOffset
            heightOffset = (prev + available.y).coerceIn(heightOffsetLimit, 0f)
            val consumedY = heightOffset - prev
            return if (consumedY != 0f) Offset(0f, consumedY) else Offset.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (heightOffsetLimit >= 0f) return Velocity.Zero
            val fraction = collapsedFraction
            if (fraction <= 0.02f) {
                heightOffset = 0f
                return Velocity.Zero
            }
            if (fraction >= 0.98f) {
                heightOffset = heightOffsetLimit
                return Velocity.Zero
            }
            val target = when {
                available.y < -300f -> heightOffsetLimit
                available.y > 300f -> 0f
                fraction >= 0.5f -> heightOffsetLimit
                else -> 0f
            }
            val gen = ++snapGeneration
            val anim = Animatable(heightOffset)
            anim.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            ) {
                if (gen == snapGeneration) {
                    heightOffset = value
                }
            }
            return Velocity.Zero
        }
    }
}

internal fun computeOneUILargeTopBarDefaultHeightDp(
    screenWidthDp: Int,
    screenHeightDp: Int,
): Float = when {
    screenWidthDp > screenHeightDp && screenHeightDp >= 600 ->
        (screenHeightDp * 0.28f).coerceIn(180f, 280f)
    screenWidthDp > screenHeightDp ->
        (screenHeightDp * 0.24f).coerceIn(132f, 168f)
    else ->
        (screenHeightDp * 0.30f).coerceIn(160f, 300f)
}

@Composable
fun rememberOneUICollapsingHeaderState(): OneUICollapsingHeaderState =
    remember { OneUICollapsingHeaderState() }

/**
 * Signature One UI 8/9 Viewing Area + Interaction Area collapsing top app bar.
 */
@Composable
fun OneUILargeTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    titleBadge: (@Composable () -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    scrollState: OneUICollapsingHeaderState? = null,
    expandedHeightOverride: Dp? = null,
    backdrop: AppBackdropHolder? = LocalPageBackdrop.current
) {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    // Portrait phones use ~28% Viewing Area; landscape or split panes tighten via override or 24% cap.
    val defaultExpanded = computeOneUILargeTopBarDefaultHeightDp(
        screenWidthDp = configuration.screenWidthDp,
        screenHeightDp = configuration.screenHeightDp,
    ).dp
    val expandedHeight = expandedHeightOverride ?: defaultExpanded
    val collapsedHeight = OneUITokens.CollapsedTopBarHeight
    val maxCollapsePx = with(density) { (expandedHeight - collapsedHeight).toPx().coerceAtLeast(0f) }

    LaunchedEffect(scrollState, maxCollapsePx) {
        if (scrollState != null) {
            scrollState.heightOffsetLimit = -maxCollapsePx
            scrollState.heightOffset = scrollState.heightOffset.coerceIn(-maxCollapsePx, 0f)
        }
    }

    val fraction = scrollState?.collapsedFraction ?: 1f
    val currentHeight = if (scrollState != null) {
        expandedHeight + with(density) { scrollState.heightOffset.toDp() }
    } else {
        collapsedHeight
    }
    val blurActive = backdrop?.isActive == true
    val bg = MaterialTheme.colorScheme.surface
    val fg = MaterialTheme.colorScheme.onSurface

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (blurActive) {
                    val collapsedScrim = fraction.coerceIn(0f, 1f)
                    Modifier
                        .appProgressiveTopBarBlur(backdrop, blurRadius = 18f)
                        .background(
                            Brush.verticalGradient(
                                0.0f to bg.copy(alpha = 0.25f + 0.73f * collapsedScrim),
                                0.90f to bg.copy(alpha = 0.16f + 0.78f * collapsedScrim),
                                1.0f to Color.Transparent
                            )
                        )
                } else {
                    Modifier.background(bg)
                }
            )
            .statusBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(currentHeight)
        ) {
            // Upper Viewing Area: centered large Light/Regular title that fades out on scroll
            if (scrollState != null && fraction < 0.95f) {
                val expandedAlpha = (1f - fraction * 2.1f).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp)
                        .padding(bottom = 24.dp)
                        .graphicsLayer {
                            alpha = expandedAlpha
                            translationY = -fraction * 16.dp.toPx()
                        },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (onTitleClick != null) {
                            Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onTitleClick
                            )
                        } else {
                            Modifier
                        }
                    ) {
                        Text(
                            text = title,
                            fontSize = if (subtitle.isNotEmpty()) 30.sp else 34.sp,
                            lineHeight = if (subtitle.isNotEmpty()) 36.sp else 40.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.sp,
                            color = fg,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        titleBadge?.invoke()
                    }
                    if (subtitle.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = subtitle,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Bottom pinned Interaction Toolbar strip (64dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(collapsedHeight)
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompositionLocalProvider(LocalContentColor provides fg) {
                    navigationIcon()
                }
                val collapsedTitleAlpha = if (scrollState == null) {
                    1f
                } else {
                    ((fraction - 0.55f) / 0.45f).coerceIn(0f, 1f)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp)
                        .graphicsLayer { alpha = collapsedTitleAlpha },
                    verticalArrangement = Arrangement.Center
                ) {
                    if (collapsedTitleAlpha > 0.01f) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = if (onTitleClick != null) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onTitleClick
                                )
                            } else {
                                Modifier
                            }
                        ) {
                            Text(
                                text = title,
                                fontSize = if (subtitle.isNotEmpty()) 18.sp else 19.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            titleBadge?.invoke()
                        }
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                fontSize = 13.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompositionLocalProvider(LocalContentColor provides fg) {
                        actions()
                    }
                }
            }
        }
        if (!blurActive && fraction > 0.85f) {
            val dividerAlpha = 0.28f * ((fraction - 0.85f) / 0.15f).coerceIn(0f, 1f)
            androidx.compose.material3.HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = dividerAlpha)
            )
        }
        bottomContent()
    }
}

/**
 * Compact One UI 8/9 pinned top bar for dense screens (Photos, Drive, WebView modals).
 */
@Composable
fun OneUISmallTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    titleBadge: (@Composable () -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
    containerColor: Color? = null,
    titleContentColor: Color? = null,
    centerTitle: Boolean = false,
    backdrop: AppBackdropHolder? = LocalPageBackdrop.current
) {
    val blurActive = backdrop?.isActive == true && containerColor == null
    val bg = containerColor ?: MaterialTheme.colorScheme.surface
    val fg = titleContentColor ?: MaterialTheme.colorScheme.onSurface

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (blurActive) {
                    Modifier
                        .appProgressiveTopBarBlur(backdrop)
                        .background(
                            Brush.verticalGradient(
                                0.0f to bg.copy(alpha = 0.86f),
                                0.82f to bg.copy(alpha = 0.72f),
                                1.0f to Color.Transparent
                            )
                        )
                } else {
                    Modifier.background(bg)
                }
            )
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OneUITokens.CollapsedTopBarHeight)
                .padding(start = 18.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompositionLocalProvider(LocalContentColor provides fg) {
                navigationIcon()
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = if (centerTitle) Alignment.CenterHorizontally else Alignment.Start
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = if (onTitleClick != null) {
                        Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onTitleClick
                        )
                    } else {
                        Modifier
                    }
                ) {
                    Text(
                        text = title,
                        fontSize = if (subtitle.isNotEmpty()) 18.sp else 19.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    titleBadge?.invoke()
                }
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompositionLocalProvider(LocalContentColor provides fg) {
                    actions()
                }
            }
        }
        bottomContent()
    }
}

/**
 * Samsung One UI signature toggle switch: sleek pill track + crisp spring-animated white circle thumb.
 */
@Composable
fun OneUISwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val uncheckedTrack = if (isDark) Color(0xFF636368) else Color(0xFFA3A3A7)
    val uncheckedThumbBorder = if (isDark) Color(0xFF8F8F8F) else Color(0xFF8C8C8C)
    val trackColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary else uncheckedTrack,
        animationSpec = tween(durationMillis = 180),
        label = "oneUiSwitchTrack"
    )
    val thumbOffsetRaw by animateDpAsState(
        targetValue = if (checked) 14.dp else 2.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 500f),
        label = "oneUiSwitchThumb"
    )
    val thumbOffset = thumbOffsetRaw.coerceAtLeast(0.dp)

    val interactionSource = remember { MutableInteractionSource() }
    val toggleModifier = if (onCheckedChange != null) {
        Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            interactionSource = interactionSource,
            indication = null,
            onValueChange = onCheckedChange
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .size(width = OneUITokens.SwitchWidth, height = OneUITokens.SwitchHeight)
            .clip(CircleShape)
            .background(trackColor)
            .then(toggleModifier),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color(0xFFFCFCFF))
                .then(
                    if (!checked) {
                        Modifier.border(width = 1.dp, color = uncheckedThumbBorder, shape = CircleShape)
                    } else {
                        Modifier
                    }
                )
        )
    }
}

/**
 * Samsung One UI signature bottom-anchored dialog with 26dp corners and vertically divided
 * full-width text action buttons positioned inside the thumb Interaction Area.
 */
@Composable
fun OneUIAlertDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    isDestructive: Boolean = false,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(false) }
    var isDismissing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        visible = true
    }

    fun dismissAnimated(after: () -> Unit) {
        if (isDismissing) return
        isDismissing = true
        visible = false
        scope.launch {
            delay(OneUIMotion.DialogDismissDelayMs)
            after()
        }
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val targetScrimAlpha = if (isDark) OneUIMotion.DialogScrimAlphaDark else OneUIMotion.DialogScrimAlphaLight
    val travelPx = with(LocalDensity.current) { OneUIMotion.DialogTravelDistance.roundToPx() }
    val scrimAlpha by animateFloatAsState(
        targetValue = if (visible) targetScrimAlpha else 0f,
        animationSpec = tween(
            durationMillis = if (visible) 200 else 150,
            easing = OneUIMotion.SineOut80
        ),
        label = "oneUiDialogScrim"
    )
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp * 0.84f).dp

    Dialog(
        onDismissRequest = { dismissAnimated(onDismissRequest) },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.setWindowAnimations(0)
            dialogWindow?.setDimAmount(0f)
        }

        val backdropInteraction = remember { MutableInteractionSource() }
        val cardInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(
                    interactionSource = backdropInteraction,
                    indication = null,
                    onClick = { dismissAnimated(onDismissRequest) }
                )
                .imePadding()
                .navigationBarsPadding()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(
                    animationSpec = tween(
                        durationMillis = OneUIMotion.DialogEnterDurationMs,
                        easing = OneUIMotion.SineOut80
                    ),
                    initialOffsetY = { travelPx }
                ) + fadeIn(
                    animationSpec = tween(
                        durationMillis = OneUIMotion.DialogEnterAlphaMs,
                        easing = OneUIMotion.SineOut80
                    )
                ),
                exit = slideOutVertically(
                    animationSpec = tween(
                        durationMillis = OneUIMotion.DialogExitDurationMs,
                        easing = OneUIMotion.SineOut80
                    ),
                    targetOffsetY = { travelPx }
                ) + fadeOut(
                    animationSpec = tween(
                        durationMillis = OneUIMotion.DialogExitAlphaMs,
                        easing = LinearEasing
                    )
                )
            ) {
                Surface(
                    shape = RoundedCornerShape(OneUITokens.DialogCornerRadius),
                    color = MaterialTheme.colorScheme.surfaceBright,
                    tonalElevation = 0.dp,
                    shadowElevation = 8.dp,
                    modifier = modifier
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .heightIn(max = maxDialogHeight)
                        .clickable(
                            interactionSource = cardInteraction,
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Pinned title header
                        Text(
                            text = title,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)
                        )

                        // Bounded body slot: tall/scrollable contents (e.g. NativeUploadDialog) stay
                        // inside this weighted pane so the action buttons remain pinned at bottom.
                        if (!summary.isNullOrBlank() || content != null) {
                            Column(
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp)
                                    .padding(bottom = 12.dp)
                            ) {
                                if (!summary.isNullOrBlank()) {
                                    Text(
                                        text = summary,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                                    )
                                    if (content != null) {
                                        Spacer(Modifier.height(14.dp))
                                    }
                                }
                                if (content != null) {
                                    content()
                                }
                            }
                        }

                        if (confirmText != null || dismissText != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 24.dp, end = 24.dp, bottom = 20.dp, top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (dismissText != null) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 40.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                dismissAnimated { (onDismiss ?: onDismissRequest)() }
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = dismissText,
                                            fontSize = 17.sp,
                                            lineHeight = 22.sp,
                                            fontWeight = FontWeight.Normal,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                                if (dismissText != null && confirmText != null) {
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .height(20.dp)
                                            .background(MaterialTheme.colorScheme.outline)
                                    )
                                }
                                if (confirmText != null && onConfirm != null) {
                                    val confirmColor = when {
                                        !confirmEnabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                        isDestructive -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 40.dp)
                                            .clip(CircleShape)
                                            .clickable(enabled = confirmEnabled, onClick = onConfirm)
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = confirmText,
                                            fontSize = 17.sp,
                                            lineHeight = 22.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = confirmColor
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One UI 26dp rounded floating popup menu with radio checkmark highlight and hairline dividers.
 */
@Composable
fun OneUIPopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<AppPopupMenuItem>
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(OneUITokens.PopupCornerRadius),
        containerColor = MaterialTheme.colorScheme.surfaceBright,
        tonalElevation = 0.dp,
        shadowElevation = 4.dp,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Spacer(Modifier.height(6.dp))
        items.forEach { item ->
            if (item.dividerBefore) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    thickness = OneUITokens.DividerThickness,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            DropdownMenuItem(
                modifier = Modifier
                    .widthIn(min = 168.dp)
                    .heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 24.dp),
                text = {
                    Text(
                        text = item.label,
                        fontSize = 16.sp,
                        fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            !item.enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            item.selected -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                },
                leadingIcon = item.icon?.let { vec ->
                    {
                        Icon(
                            imageVector = vec,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = if (item.selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                },
                trailingIcon = if (item.selected) {
                    {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    null
                },
                enabled = item.enabled,
                onClick = {
                    onDismissRequest()
                    item.onClick()
                }
            )
        }
        Spacer(Modifier.height(6.dp))
    }
}

/**
 * One UI sliding pill segmented switcher respecting exact caller width constraints.
 */
@Composable
fun OneUISegmentedTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp
) {
    if (tabs.isEmpty()) return
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val trackColor = if (isDark) OneUITokens.DarkCardHighest else OneUITokens.LightCardHighest
    val pillColor = OneUITokens.SegmentSelected
    val unselectedTextColor = if (isDark) OneUITokens.DarkSubheader else OneUITokens.LightSubheader
    val clampedIndex = selectedIndex.coerceIn(0, tabs.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .height(height)
            .clip(CircleShape)
            .background(trackColor)
            .padding(2.dp)
    ) {
        val tabWidth = maxWidth / tabs.size
        val indicatorOffsetRaw by animateDpAsState(
            targetValue = tabWidth * clampedIndex,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 460f),
            label = "oneUiSegmentedPill"
        )
        val indicatorOffset = indicatorOffsetRaw.coerceAtLeast(0.dp)

        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(pillColor)
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, label ->
                val selected = index == clampedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { onSelect(index) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) Color(0xFFFAFAFF) else unselectedTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * One UI 8.5 / 9 floating frosted capsule bottom bar (slimmer 56dp Samsung profile with full-height
 * active capsule) gated by [AppMaterialConfig.isFloatingNavBarActiveNow]; falls back to a clean
 * docked bar when advanced materials or floating pill mode is turned off.
 */
@Composable
fun OneUIBottomNavBar(
    items: List<AppNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: AppBackdropHolder? = LocalRootBackdrop.current
) {
    val materialConfig = LocalAppMaterialConfig.current
    val blurActive = backdrop?.isActive == true
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val pillShape = CircleShape
    val unselectedIconColor = if (isDark) Color(0xFFCCCCCE) else Color(0xFF4D4D52)
    val unselectedLabelColor = if (isDark) Color(0xFFB7B7BB) else Color(0xFF636368)
    val selectedCapsuleColor = if (isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }

    if (materialConfig.isFloatingNavBarActiveNow) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 430.dp)
                    .height(56.dp)
                    .then(
                        if (blurActive) {
                            Modifier.appGlassPill(
                                backdrop = backdrop,
                                shape = pillShape,
                                tier = GlassHighlightTier.MIDDLE,
                                blurRadius = 26f,
                                tintAlphaLight = 0.72f,
                                tintAlphaDark = 0.62f
                            )
                        } else {
                            Modifier
                                .shadow(elevation = 4.dp, shape = pillShape)
                                .clip(pillShape)
                                .background(MaterialTheme.colorScheme.surfaceBright.copy(alpha = 0.92f))
                                .border(
                                    width = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    shape = pillShape
                                )
                        }
                    )
                    .padding(4.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val shrinkToFit = items.size * 64 + 8 > 430
                items.forEachIndexed { index, item ->
                    val selected = index == selectedIndex
                    val activePillColor = if (selected) selectedCapsuleColor else Color.Transparent
                    val iconColor = if (selected) MaterialTheme.colorScheme.onSurface else unselectedIconColor
                    val labelColor = if (selected) MaterialTheme.colorScheme.onSurface else unselectedLabelColor
                    val itemSizeModifier = if (shrinkToFit) {
                        Modifier
                            .weight(1f)
                            .widthIn(min = 56.dp, max = 64.dp)
                            .height(48.dp)
                    } else {
                        Modifier.size(width = 64.dp, height = 48.dp)
                    }
                    Column(
                        modifier = itemSizeModifier
                            .clip(CircleShape)
                            .background(activePillColor)
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = { onSelect(index) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = iconColor,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = item.label,
                            style = TextStyle(
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            ),
                            color = labelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .then(
                    if (blurActive) {
                        Modifier.appDockedBarBlur(backdrop)
                    } else {
                        Modifier.background(MaterialTheme.colorScheme.surface)
                    }
                )
        ) {
            if (!blurActive) {
                HorizontalDivider(
                    thickness = OneUITokens.DividerThickness,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(60.dp)
                    .padding(horizontal = 8.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    val selected = index == selectedIndex
                    val iconColor = if (selected) MaterialTheme.colorScheme.onSurface else unselectedIconColor
                    val labelColor = if (selected) MaterialTheme.colorScheme.onSurface else unselectedLabelColor
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(18.dp))
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                onClick = { onSelect(index) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) selectedCapsuleColor else Color.Transparent)
                                .padding(horizontal = 16.dp, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = iconColor,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            style = TextStyle(
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            ),
                            color = labelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Standard width of the collapsed Samsung One UI icon-only side navigation rail.
 */
val OneUICollapsedSideRailWidth: Dp = 64.dp

/**
 * Samsung One UI 8.5 expandable side navigation rail for foldables and tablets:
 *  - Collapsed (`64.dp`): icon-only rail with top-left hamburger toggle and 14dp rounded square active pill.
 *  - Expanded (`264.dp`): smoothly animates into a floating 26dp rounded frosted-glass drawer overlay
 *    revealing icon + label rows and a top-right Settings shortcut without reflowing main content.
 */
@Composable
fun OneUISideNavRail(
    items: List<AppNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onExpandedChange: (Boolean) -> Unit = {},
    onOpenSettings: (() -> Unit)? = null,
    backdrop: AppBackdropHolder? = null
) {
    BackHandler(enabled = expanded) {
        onExpandedChange(false)
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val blurActive = backdrop?.isActive == true
    // Use critically-damped (NoBouncy) spring so animated padding, radius, and alpha never
    // overshoot below 0.dp / 0f on collapse (which would throw "Padding must be non-negative").
    val railSpringFloat = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f)
    val railSpringDp = spring<Dp>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f)
    val expandProgressRaw by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = railSpringFloat,
        label = "oneUiRailProgress"
    )
    val expandProgress = expandProgressRaw.coerceIn(0f, 1f)
    val panelWidthRaw by animateDpAsState(
        targetValue = if (expanded) 264.dp else OneUICollapsedSideRailWidth,
        animationSpec = railSpringDp,
        label = "oneUiRailWidth"
    )
    val panelWidth = panelWidthRaw.coerceAtLeast(OneUICollapsedSideRailWidth)
    val outerHorizontalMarginRaw by animateDpAsState(
        targetValue = if (expanded) 10.dp else 0.dp,
        animationSpec = railSpringDp,
        label = "oneUiRailMarginH"
    )
    val outerHorizontalMargin = outerHorizontalMarginRaw.coerceAtLeast(0.dp)
    val outerVerticalMarginRaw by animateDpAsState(
        targetValue = if (expanded) 10.dp else 0.dp,
        animationSpec = railSpringDp,
        label = "oneUiRailMarginV"
    )
    val outerVerticalMargin = outerVerticalMarginRaw.coerceAtLeast(0.dp)
    val panelRadiusRaw by animateDpAsState(
        targetValue = if (expanded) 26.dp else 0.dp,
        animationSpec = railSpringDp,
        label = "oneUiRailRadius"
    )
    val panelRadius = panelRadiusRaw.coerceAtLeast(0.dp)
    val panelShape = RoundedCornerShape(panelRadius)
    val collapsedBg = MaterialTheme.colorScheme.background
    val expandedCardBg = if (isDark) Color(0xFF1F1F23) else MaterialTheme.colorScheme.surfaceContainer

    Box(
        modifier = modifier
            .fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(
                start = outerHorizontalMargin,
                top = outerVerticalMargin,
                bottom = outerVerticalMargin
            )
    ) {
        Column(
            modifier = Modifier
                .width(panelWidth)
                .fillMaxHeight()
                .then(
                    when {
                        expandProgress > 0.02f && blurActive -> {
                            Modifier.appGlassPill(
                                backdrop = backdrop,
                                shape = panelShape,
                                tier = GlassHighlightTier.BIG,
                                blurRadius = 30f,
                                tintColor = expandedCardBg,
                                tintAlphaLight = 0.82f,
                                tintAlphaDark = 0.78f
                            )
                        }

                        expandProgress > 0.02f -> {
                            Modifier
                                .shadow(elevation = (14f * expandProgress).dp, shape = panelShape)
                                .clip(panelShape)
                                .background(expandedCardBg)
                                .border(
                                    width = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f * expandProgress),
                                    shape = panelShape
                                )
                        }

                        else -> {
                            Modifier.background(collapsedBg)
                        }
                    }
                )
                .padding(horizontal = 10.dp, vertical = 12.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Header row: top-left hamburger toggle + fading top-right Settings gear (One UI 8.5 style)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onExpandedChange(!expanded) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(23.dp)
                    )
                }
                if (expandProgress > 0.15f && onOpenSettings != null) {
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .graphicsLayer { alpha = ((expandProgress - 0.15f) / 0.85f).coerceIn(0f, 1f) }
                            .clip(CircleShape)
                            .clickable {
                                onExpandedChange(false)
                                onOpenSettings()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val activeBg = when {
                    !selected -> Color.Transparent
                    isDark -> Color.White.copy(alpha = 0.14f)
                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
                }
                val contentColor = when {
                    !selected -> MaterialTheme.colorScheme.onSurfaceVariant
                    isDark -> Color.White
                    else -> MaterialTheme.colorScheme.primary
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(activeBg)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = {
                                onSelect(index)
                                if (expanded) onExpandedChange(false)
                            }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(44.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    if (expandProgress > 0.12f) {
                        Text(
                            text = item.label,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) contentColor else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(start = 6.dp, end = 12.dp)
                                .graphicsLayer {
                                    alpha = ((expandProgress - 0.12f) / 0.88f).coerceIn(0f, 1f)
                                }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Exact Compose port of Samsung One UI 8.5's `sem_progress_material.xml` 4-dot progress indicator:
 *  - `2000ms` cycle rotating linearly `0° -> 720°`
 *  - 4 translucent blue-cyan-mint gradient dots (`#387AFF` <-> `#3DCC87`) orbiting inward
 *    (`84 -> 40 -> 5` with subtle overshoot at center), scaling `1x -> 2x -> 1x` and breathing
 *    in alpha (`0.45 / 0.55 / 0.70`) so they merge into a luminous central orb before bursting
 *    back out into 4 dots.
 *  - Pass [progress] in `0f..1f` for interactive pull-to-refresh blooming before release.
 */
@Composable
fun OneUILoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    color: Color? = null,
    progress: Float? = null
) {
    // Official Samsung One UI 8.5 cubic-bezier easings extracted from sem_progress_material.xml
    val distEase0 = remember { CubicBezierEasing(0.497f, 0.000f, 0.833f, 0.571f) }
    val distEase1 = remember { CubicBezierEasing(0.344f, 0.830f, 0.605f, 1.000f) }
    val distEase2 = remember { CubicBezierEasing(0.117f, 0.126f, 0.312f, 1.000f) }
    val scaleEaseUp = remember { CubicBezierEasing(0.499f, 0.000f, 0.765f, 1.000f) }
    val scaleEaseDown = remember { CubicBezierEasing(0.091f, 0.000f, 0.000f, 1.000f) }
    val alphaEase0 = remember { CubicBezierEasing(0.497f, 0.763f, 0.605f, 1.000f) }
    val alphaEase2 = remember { CubicBezierEasing(0.497f, 0.933f, 0.605f, 1.000f) }
    val alphaEase13 = remember { CubicBezierEasing(0.497f, 1.399f, 0.605f, 1.000f) }

    val elapsedMs: Float = if (progress != null) {
        progress.coerceIn(0f, 1f) * 2000f
    } else {
        val transition = rememberInfiniteTransition(label = "oneUiLoadingSpin")
        val animated by transition.animateFloat(
            initialValue = 0f,
            targetValue = 2000f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "oneUiLoadingMs"
        )
        animated
    }

    // Exact One UI 8.5 gradient color stops per dot extracted from $sem_vector_drawable_progress_bar__0..3.xml
    // (Samsung keeps the signature blue-cyan-mint 4-dot palette even when Color Palette / Monet is enabled).
    val dotPalettes: List<List<Pair<Float, Color>>> = remember(color) {
        if (color != null) {
            listOf(
                listOf(0f to color.copy(alpha = 0.90f), 1f to color.copy(alpha = 0.62f)),
                listOf(0f to color.copy(alpha = 0.65f), 1f to color.copy(alpha = 0.85f)),
                listOf(0f to color.copy(alpha = 0.62f), 1f to color.copy(alpha = 0.90f)),
                listOf(0f to color.copy(alpha = 0.90f), 1f to color.copy(alpha = 0.75f))
            )
        } else {
            listOf(
                listOf(
                    0.000f to Color(0xE63DCC87),
                    0.250f to Color(0xE63BA3C3),
                    0.500f to Color(0xE6387AFF),
                    0.806f to Color(0xB7398AE8),
                    1.000f to Color(0x993BA3C3)
                ),
                listOf(
                    0.000f to Color(0x993BA3C3),
                    0.612f to Color(0x993CB3AC),
                    1.000f to Color(0x993DCC87)
                ),
                listOf(
                    0.000f to Color(0x99387AFF),
                    0.612f to Color(0xC83A92DB),
                    1.000f to Color(0xE63CB9A2)
                ),
                listOf(
                    0.000f to Color(0xE63DCC87),
                    0.612f to Color(0xE63DC591),
                    1.000f to Color(0xE63CB9A2)
                )
            )
        }
    }

    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val vpScale = minOf(this.size.width, this.size.height) / 96f

        val rotationDeg: Float
        val groupScale: Float
        val dist: Float
        val alpha0: Float
        val alpha1: Float
        val alpha2: Float
        val alpha3: Float

        if (progress != null) {
            val p = progress.coerceIn(0f, 1f)
            val eased = distEase2.transform(p)
            rotationDeg = 270f * p
            groupScale = 1.6f - 0.6f * eased
            dist = 5f + 79f * eased
            alpha0 = 0.45f + 0.55f * p
            alpha1 = 0.70f + 0.30f * p
            alpha2 = 0.55f + 0.45f * p
            alpha3 = 0.70f + 0.30f * p
        } else {
            val tMs = elapsedMs
            rotationDeg = 720f * (tMs / 2000f)

            // Radial distance from center (120, 120) in 240x240 group space
            dist = when {
                tMs < 633f -> {
                    val u = distEase0.transform((tMs / 633f).coerceIn(0f, 1f))
                    cubicBezier1D(84.0f, 76.667f, 53.167f, 40.0f, u)
                }

                tMs < 1099f -> {
                    val u = distEase1.transform(((tMs - 633f) / 466f).coerceIn(0f, 1f))
                    cubicBezier1D(40.0f, 26.833f, -2.333f, 5.0f, u)
                }

                tMs < 1799f -> {
                    val u = distEase2.transform(((tMs - 1099f) / 700f).coerceIn(0f, 1f))
                    cubicBezier1D(5.0f, 12.333f, 70.833f, 84.0f, u)
                }

                else -> 84.0f
            }

            // Group c2 scale: 1.0 -> 2.0 -> 1.0
            groupScale = when {
                tMs < 633f -> 1f
                tMs < 1099f -> 1f + scaleEaseUp.transform(((tMs - 633f) / 466f).coerceIn(0f, 1f))
                tMs < 1799f -> 2f - scaleEaseDown.transform(((tMs - 1099f) / 700f).coerceIn(0f, 1f))
                else -> 1f
            }

            // Per-dot fillAlpha curves during center merge
            fun evalAlpha(minAlpha: Float, easing: CubicBezierEasing): Float = when {
                tMs < 633f -> 1f
                tMs < 1099f -> {
                    val u = easing.transform(((tMs - 633f) / 466f).coerceIn(0f, 1f))
                    (1f - (1f - minAlpha) * u).coerceIn(0f, 1f)
                }

                tMs < 1799f -> {
                    val u = easing.transform(((tMs - 1099f) / 700f).coerceIn(0f, 1f))
                    (minAlpha + (1f - minAlpha) * u).coerceIn(0f, 1f)
                }

                else -> 1f
            }
            alpha0 = evalAlpha(0.45f, alphaEase0)
            alpha1 = evalAlpha(0.70f, alphaEase13)
            alpha2 = evalAlpha(0.55f, alphaEase2)
            alpha3 = evalAlpha(0.70f, alphaEase13)
        }

        // Convert 240x240 group units -> canvas px (outer scale 0.4 * groupScale * vpScale)
        val unitPx = 0.4f * groupScale * vpScale
        val dotRadiusPx = 28f * 0.95f * unitPx
        val distPx = dist * unitPx

        val centers = arrayOf(
            Offset(cx - distPx, cy), // Cir_0 (Left)
            Offset(cx, cy - distPx), // Cir_1 (Top)
            Offset(cx + distPx, cy), // Cir_2 (Right)
            Offset(cx, cy + distPx)  // Cir_3 (Bottom)
        )
        val alphas = floatArrayOf(alpha0, alpha1, alpha2, alpha3)
        // Gradient vectors per dot in local circle units (scaled by 0.95 * unitPx)
        val gradStart = arrayOf(
            Offset(22.96f, 80.87f),
            Offset(-15.84f, -8.05f),
            Offset(9.47f, -29.21f),
            Offset(-16.32f, 9.57f)
        )
        val gradEnd = arrayOf(
            Offset(-9.16f, -97.58f),
            Offset(39.41f, 9.76f),
            Offset(-5.48f, 32.39f),
            Offset(69.63f, -33.02f)
        )

        withTransform({
            rotate(degrees = rotationDeg, pivot = Offset(cx, cy))
        }) {
            val localScale = 0.95f * unitPx
            for (i in 0 until 4) {
                val c = centers[i]
                val brush = Brush.linearGradient(
                    colorStops = dotPalettes[i].toTypedArray(),
                    start = Offset(c.x + gradStart[i].x * localScale, c.y + gradStart[i].y * localScale),
                    end = Offset(c.x + gradEnd[i].x * localScale, c.y + gradEnd[i].y * localScale)
                )
                drawCircle(
                    brush = brush,
                    radius = dotRadiusPx,
                    center = c,
                    alpha = alphas[i]
                )
            }
        }
    }
}

private fun cubicBezier1D(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
    val inv = 1f - t
    return inv * inv * inv * p0 +
        3f * inv * inv * t * p1 +
        3f * inv * t * t * p2 +
        t * t * t * p3
}
