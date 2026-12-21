package app.acloudroid.qwq.ui.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.acloudroid.qwq.ui.theme.LocalMaterial1Colors
import app.acloudroid.qwq.ui.theme.Material1Tokens

/** True inside a solid colored Material 1 ActionBar so nested controls flatten into bar actions. */
val LocalOnMaterial1AppBar = compositionLocalOf { false }

/**
 * Draws an authentic Android 5.0–7.1 directional key-light shadow strip extending outside the
 * composable's edge (zero layout height impact, casts directly over sibling content below).
 */
internal fun Modifier.material1BottomDropShadow(
    height: Dp = 5.dp,
    alpha: Float = 0.24f
): Modifier = this
    .zIndex(8f)
    .drawWithContent {
        drawContent()
        val h = height.toPx()
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Black.copy(alpha = alpha),
                    0.45f to Color.Black.copy(alpha = alpha * 0.35f),
                    1.0f to Color.Transparent
                ),
                startY = size.height,
                endY = size.height + h
            ),
            topLeft = Offset(0f, size.height),
            size = Size(size.width, h)
        )
    }

internal fun Modifier.material1TopDropShadow(
    height: Dp = 6.dp,
    alpha: Float = 0.22f
): Modifier = this
    .zIndex(8f)
    .drawWithContent {
        drawContent()
        val h = height.toPx()
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Transparent,
                    0.55f to Color.Black.copy(alpha = alpha * 0.35f),
                    1.0f to Color.Black.copy(alpha = alpha)
                ),
                startY = -h,
                endY = 0f
            ),
            topLeft = Offset(0f, -h),
            size = Size(size.width, h)
        )
    }

internal fun Modifier.material1EndDropShadow(
    width: Dp = 5.dp,
    alpha: Float = 0.20f
): Modifier = this
    .zIndex(8f)
    .drawWithContent {
        drawContent()
        val w = width.toPx()
        drawRect(
            brush = Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to Color.Black.copy(alpha = alpha),
                    0.45f to Color.Black.copy(alpha = alpha * 0.35f),
                    1.0f to Color.Transparent
                ),
                startX = size.width,
                endX = size.width + w
            ),
            topLeft = Offset(size.width, 0f),
            size = Size(w, size.height)
        )
    }

/**
 * Draws an authentic 2014–2016 Android 5.0 key-light paper shadow beneath a 2dp Material card:
 * crisp 1dp bottom contact shadow + soft downward-offset ambient drop shadow so cards visibly
 * float above the `#EEEEEE` / `#303030` canvas (far punchier than Android 12+ washed-out shadows).
 */
internal fun Modifier.material1CardShadow(
    cornerRadius: Dp = Material1Tokens.CardCornerRadius,
    isDark: Boolean = false
): Modifier = this.drawBehind {
    val r = cornerRadius.toPx()
    val softDepth = 4.dp.toPx()
    val contactDepth = 1.2.dp.toPx()
    val spreadX = 1.dp.toPx()
    val bottomAlpha = if (isDark) 0.42f else 0.16f
    val contactAlpha = if (isDark) 0.50f else 0.14f

    // Soft downward-offset ambient shadow
    drawRoundRect(
        color = Color.Black.copy(alpha = bottomAlpha * 0.45f),
        topLeft = Offset(-spreadX * 0.5f, 1.5.dp.toPx()),
        size = Size(size.width + spreadX, size.height + softDepth * 0.65f),
        cornerRadius = CornerRadius(r + 1.dp.toPx(), r + 1.dp.toPx())
    )
    // Mid-layer key-light shadow directly below the card's bottom edge
    drawRoundRect(
        color = Color.Black.copy(alpha = bottomAlpha),
        topLeft = Offset(0f, 1.dp.toPx()),
        size = Size(size.width, size.height + contactDepth),
        cornerRadius = CornerRadius(r, r)
    )
    // Crisp 1px bottom contact edge (signature Android 5.0 CardView baseline)
    drawRect(
        color = Color.Black.copy(alpha = contactAlpha),
        topLeft = Offset(r * 0.5f, size.height),
        size = Size((size.width - r).coerceAtLeast(0f), 1.dp.toPx())
    )
}

/**
 * Draws an authentic Android 5.0 key-light circular drop shadow underneath a floating FAB disc.
 */
internal fun Modifier.material1FabShadow(
    isDark: Boolean = false
): Modifier = this.drawBehind {
    val radius = size.minDimension * 0.5f
    val center = Offset(size.width * 0.5f, size.height * 0.5f + 4.dp.toPx())
    val maxAlpha = if (isDark) 0.55f else 0.34f
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color.Black.copy(alpha = maxAlpha),
                0.62f to Color.Black.copy(alpha = maxAlpha * 0.55f),
                1.0f to Color.Transparent
            ),
            center = center,
            radius = radius + 6.dp.toPx()
        ),
        radius = radius + 6.dp.toPx(),
        center = center
    )
}

/**
 * Authentic Android 5.0–7.1 Material 1 ActionBar:
 *  - Darker `colorPrimaryDark` status bar strip above the bar
 *  - Solid 56dp `colorPrimary` (Light) / `#212121` (Dark) ActionBar
 *  - Crisp 4dp elevation shadow casting onto the paper canvas below
 *  - High-contrast `onPrimary` (white) title, subtitle, badge, and action icons
 */
@Composable
fun Material1SmallTopBar(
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
    centerTitle: Boolean = false
) {
    val m1 = LocalMaterial1Colors.current
    val barBg = containerColor ?: m1.appBarContainer
    val barFg = titleContentColor ?: if (containerColor != null) {
        if (containerColor.luminance() > 0.56f) Color(0xFF212121) else Color.White
    } else {
        m1.appBarContent
    }
    val subFg = barFg.copy(alpha = 0.78f)
    val statusBg = if (containerColor != null) {
        app.acloudroid.qwq.ui.theme.darkenForStatusBar(containerColor)
    } else {
        m1.statusBarColor
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .material1BottomDropShadow(
                height = 5.dp,
                alpha = if (m1.isDark) 0.38f else 0.24f
            ),
        color = barBg,
        contentColor = barFg,
        shape = RectangleShape,
        shadowElevation = Material1Tokens.AppBarElevation,
        tonalElevation = 0.dp
    ) {
        CompositionLocalProvider(
            LocalContentColor provides barFg,
            LocalOnMaterial1AppBar provides true
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Iconic Android 5.0–7.1 colorPrimaryDark status bar band
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(statusBg)
                        .statusBarsPadding()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    navigationIcon()
                    // Authentic Material 1 ActionBars are strictly left-aligned (never centered).
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 12.dp, end = 8.dp),
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.Center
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
                                fontSize = 20.sp,
                                lineHeight = 24.sp,
                                fontWeight = FontWeight.Medium,
                                color = barFg,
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
                                color = subFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        actions()
                    }
                }
                bottomContent()
            }
        }
    }
}

/**
 * Classic Android 5.0–7.1 `SwitchCompat`:
 *  - Thin 36×14dp rounded track (`primary` at 50% alpha when ON)
 *  - Oversized 20dp circular thumb with real 2dp elevation shadow protruding outside the track
 */
@Composable
fun Material1Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val m1 = LocalMaterial1Colors.current
    val cs = MaterialTheme.colorScheme
    val accent = m1.accent
    val trackOn = accent.copy(alpha = 0.50f)
    val trackOff = if (m1.isDark) Color.White.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.38f)
    val thumbOn = accent
    val thumbOff = if (m1.isDark) Color(0xFFBDBDBD) else Color(0xFFFAFAFA)

    val trackColor by animateColorAsState(
        targetValue = (if (checked) trackOn else trackOff).let { if (enabled) it else it.copy(alpha = it.alpha * 0.45f) },
        animationSpec = tween(durationMillis = 150),
        label = "m1SwitchTrack"
    )
    val thumbColor by animateColorAsState(
        targetValue = (if (checked) thumbOn else thumbOff).let {
            if (enabled) it else cs.onSurface.copy(alpha = 0.28f)
        },
        animationSpec = tween(durationMillis = 150),
        label = "m1SwitchThumb"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 18.dp else 0.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 700f),
        label = "m1SwitchThumbOffset"
    )

    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(width = 38.dp, height = 24.dp)
            .then(
                if (onCheckedChange != null) {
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
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        // Slim 12dp track centered behind the 20dp circular thumb (authentic Lollipop SwitchCompat)
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(width = 34.dp, height = 12.dp)
                .clip(CircleShape)
                .background(trackColor)
        )
        // Protruding 20dp floating paper thumb with crisp drop shadow
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .shadow(elevation = if (enabled) 3.dp else 0.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(thumbColor)
                .then(
                    if (!checked && !m1.isDark) {
                        Modifier.border(0.5.dp, Color.Black.copy(alpha = 0.14f), CircleShape)
                    } else {
                        Modifier
                    }
                )
        )
    }
}

/**
 * Iconic 2016 Material Design 1 `BottomNavigationView` (56dp bar, 8dp elevation):
 *  - Shifting Colored Mode (4+ destinations, per official m1.material.io Bottom Navigation spec):
 *    the entire bar washes smoothly into the active module's saturated `colorPrimary` (Blue / Teal /
 *    Indigo / Orange / Deep Purple / Green); the active tab widens with pure white icon + 13sp label,
 *    while inactive tabs show 70% white icons.
 *  - Fixed Mode (< 4 destinations): crisp `#FFFFFF` / `#212121` paper bar with primary active tint.
 */
@Composable
fun Material1BottomNavBar(
    items: List<AppNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val m1 = LocalMaterial1Colors.current
    val cs = MaterialTheme.colorScheme
    val shifting = items.size >= 4
    val barBg = if (shifting) {
        m1.appBarContainer
    } else if (m1.isDark) {
        Material1Tokens.DarkBar
    } else {
        Material1Tokens.LightPaper
    }
    val activeFg = if (shifting) m1.appBarContent else cs.primary
    val inactiveFg = if (shifting) m1.appBarContent.copy(alpha = 0.70f) else cs.onSurfaceVariant
    val navBottomPadding = WindowInsets.navigationBars
        .only(WindowInsetsSides.Bottom)
        .asPaddingValues()
        .calculateBottomPadding()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .material1TopDropShadow(
                height = 7.dp,
                alpha = if (m1.isDark) 0.42f else 0.24f
            ),
        color = barBg,
        shape = RectangleShape,
        shadowElevation = Material1Tokens.NavBarElevation,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (!shifting) {
                HorizontalDivider(thickness = 0.5.dp, color = cs.outlineVariant)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, item ->
                    val selected = index == selectedIndex
                    val itemWeight by animateFloatAsState(
                        targetValue = if (shifting && selected) 1.38f else 1f,
                        animationSpec = tween(durationMillis = 180),
                        label = "m1NavWeight"
                    )
                    val tint by animateColorAsState(
                        targetValue = if (selected) activeFg else inactiveFg,
                        animationSpec = tween(durationMillis = 160),
                        label = "m1NavTint"
                    )
                    val topPad by animateDpAsState(
                        targetValue = if (selected) 5.dp else if (shifting) 14.dp else 8.dp,
                        animationSpec = tween(durationMillis = 180),
                        label = "m1NavPad"
                    )
                    Column(
                        modifier = Modifier
                            .weight(itemWeight)
                            .fillMaxHeight()
                            .selectable(
                                selected = selected,
                                onClick = { onSelect(index) },
                                role = Role.Tab
                            )
                            .padding(top = topPad, bottom = if (selected) 6.dp else 8.dp, start = 4.dp, end = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(24.dp)
                        )
                        if (!shifting || selected) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = item.label,
                                color = tint,
                                fontSize = if (selected) 13.sp else 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
            if (navBottomPadding > 0.dp) {
                Spacer(Modifier.height(navBottomPadding))
            }
        }
    }
}

/**
 * Classic Material 1 side rail for wide/tablet screens: elevated paper rail with sharp 4dp
 * module-colored selection stripe along the start edge (no M3 rounded pill).
 */
@Composable
fun Material1SideNavRail(
    items: List<AppNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val m1 = LocalMaterial1Colors.current
    val cs = MaterialTheme.colorScheme
    val railBg = if (m1.isDark) Material1Tokens.DarkBar else Material1Tokens.LightPaper
    val activeAccent = if (m1.isDark) cs.primary else m1.appBarContainer

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .width(76.dp)
            .material1EndDropShadow(
                width = 6.dp,
                alpha = if (m1.isDark) 0.38f else 0.22f
            ),
        color = railBg,
        shape = RectangleShape,
        shadowElevation = Material1Tokens.AppBarElevation,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .padding(vertical = 12.dp)
                .selectableGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val tint by animateColorAsState(
                    targetValue = if (selected) activeAccent else cs.onSurfaceVariant,
                    animationSpec = tween(durationMillis = 180),
                    label = "m1RailTint"
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .selectable(
                            selected = selected,
                            onClick = { onSelect(index) },
                            role = Role.Tab
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .width(4.dp)
                                .height(40.dp)
                                .background(activeAccent)
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = item.label,
                            color = tint,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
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
 * Pure circular Material 1 Floating Action Button in contrasting `colorAccent` with authentic
 * Android 5.0 6dp resting / 12dp pressed key-light drop shadow.
 */
@Composable
fun Material1Fab(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") containerColor: Color? = null,
    @Suppress("UNUSED_PARAMETER") contentColor: Color? = null,
    minSize: Dp? = null,
    content: @Composable () -> Unit
) {
    val m1 = LocalMaterial1Colors.current
    // In Material 1, FABs always pop in the module's contrasting `colorAccent` (A200/A400),
    // never muted M3 `primaryContainer` or monotone `colorPrimary`.
    FloatingActionButton(
        onClick = onClick,
        shape = CircleShape,
        containerColor = m1.accent,
        contentColor = m1.onAccent,
        elevation = FloatingActionButtonDefaults.elevation(
            defaultElevation = Material1Tokens.FabElevation,
            pressedElevation = Material1Tokens.FabPressedElevation,
            focusedElevation = Material1Tokens.FabElevation,
            hoveredElevation = 8.dp
        ),
        modifier = modifier
            .then(if (minSize != null) Modifier.size(minSize) else Modifier)
            .material1FabShadow(isDark = m1.isDark),
        content = content
    )
}

/**
 * Classic Material 1 underline tab strip (sharp 2dp accent indicator line under active tab).
 */
@Composable
fun Material1SegmentedTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    onColoredBar: Boolean = false
) {
    val m1 = LocalMaterial1Colors.current
    val cs = MaterialTheme.colorScheme
    val activeText = if (onColoredBar) m1.appBarContent else cs.primary
    val inactiveText = if (onColoredBar) m1.appBarContent.copy(alpha = 0.68f) else cs.onSurfaceVariant
    val indicatorColor = if (onColoredBar) m1.appBarContent else cs.primary
    val dividerColor = if (onColoredBar) Color.Transparent else cs.outlineVariant

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(
                            selected = selected,
                            onClick = { onSelect(index) },
                            role = Role.Tab
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label.uppercase(),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.5.sp,
                        color = if (selected) activeText else inactiveText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .background(indicatorColor)
                        )
                    }
                }
            }
        }
        if (dividerColor != Color.Transparent) {
            HorizontalDivider(thickness = 1.dp, color = dividerColor)
        }
    }
}

/**
 * Sharp 2dp-cornered Material 1 elevated Dialog with uppercase accent action buttons.
 */
@Composable
fun Material1AlertDialog(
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
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = RoundedCornerShape(Material1Tokens.DialogCornerRadius),
        containerColor = cs.surfaceContainer,
        tonalElevation = 0.dp,
        title = {
            Text(
                text = title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                color = cs.onSurface
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (!summary.isNullOrBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant
                    )
                    if (content != null) {
                        Spacer(Modifier.height(12.dp))
                    }
                }
                content?.invoke(this)
            }
        },
        confirmButton = {
            if (confirmText != null && onConfirm != null) {
                val actionColor = LocalMaterial1Colors.current.readableAccentOnSurface
                TextButton(
                    onClick = onConfirm,
                    enabled = confirmEnabled,
                    shape = RoundedCornerShape(Material1Tokens.ButtonCornerRadius)
                ) {
                    Text(
                        text = confirmText.uppercase(),
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.6.sp,
                        color = if (isDestructive) cs.error else actionColor
                    )
                }
            }
        },
        dismissButton = if (dismissText != null) {
            {
                val actionColor = LocalMaterial1Colors.current.readableAccentOnSurface
                TextButton(
                    onClick = { (onDismiss ?: onDismissRequest)() },
                    shape = RoundedCornerShape(Material1Tokens.ButtonCornerRadius)
                ) {
                    Text(
                        text = dismissText.uppercase(),
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.6.sp,
                        color = actionColor
                    )
                }
            }
        } else {
            null
        }
    )
}

/**
 * Square-top (0dp) Material 1 ModalBottomSheet on `#FFFFFF` / `#424242` paper.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Material1BottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    skipPartiallyExpanded: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = if (skipPartiallyExpanded) {
            setOf(SheetValue.Hidden, SheetValue.Expanded)
        } else {
            setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
        }
    )
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = RectangleShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp,
        dragHandle = null,
        modifier = modifier
    ) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            )
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        }
        content()
    }
}

/**
 * Sharp 2dp Material 1 elevated dropdown menu.
 */
@Composable
fun Material1PopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<AppPopupMenuItem>
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(Material1Tokens.PopupCornerRadius),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = Material1Tokens.MenuElevation,
        tonalElevation = 0.dp
    ) {
        items.forEach { item ->
            if (item.dividerBefore) {
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
            DropdownMenuItem(
                text = {
                    Text(
                        text = item.label,
                        fontWeight = if (item.selected) FontWeight.Medium else FontWeight.Normal,
                        color = if (item.selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                },
                leadingIcon = item.icon?.let { vec ->
                    {
                        Icon(
                            imageVector = vec,
                            contentDescription = null,
                            tint = if (item.selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                },
                enabled = item.enabled,
                onClick = {
                    onDismissRequest()
                    item.onClick()
                }
            )
        }
    }
}
