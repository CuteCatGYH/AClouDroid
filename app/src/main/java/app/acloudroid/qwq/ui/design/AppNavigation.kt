package app.acloudroid.qwq.ui.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.NavigationRail as MaterialNavigationRail
import androidx.compose.material3.NavigationRailItem as MaterialNavigationRailItem
import androidx.compose.material3.ShortNavigationBar as MaterialShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem as MaterialShortNavigationBarItem
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarDefaults
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBar as MiuixNavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem as MiuixNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationRail as MiuixNavigationRail
import top.yukonga.miuix.kmp.basic.NavigationRailItem as MiuixNavigationRailItem
import top.yukonga.miuix.kmp.basic.NavigationRailValue
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.rememberNavigationRailState
import top.yukonga.miuix.kmp.theme.MiuixTheme

data class AppNavItem(
    val label: String,
    val icon: ImageVector
)

@Composable
fun AppBottomNavBar(
    items: List<AppNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: AppBackdropHolder? = LocalRootBackdrop.current
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val materialConfig = LocalAppMaterialConfig.current
            val blurActive = backdrop?.isActive == true
            if (materialConfig.isFloatingNavBarActiveNow) {
                MiuixFloatingBottomNavBar(
                    items = items,
                    selectedIndex = selectedIndex,
                    onSelect = onSelect,
                    modifier = modifier,
                    backdrop = backdrop
                )
            } else {
                MiuixNavigationBar(
                    modifier = modifier.then(
                        if (blurActive) Modifier.appDockedBarBlur(backdrop) else Modifier
                    ),
                    color = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface,
                    showDivider = !blurActive
                ) {
                    items.forEachIndexed { index, item ->
                        MiuixNavigationBarItem(
                            selected = index == selectedIndex,
                            onClick = { onSelect(index) },
                            icon = item.icon,
                            label = item.label
                        )
                    }
                }
            }
        }

        UiStyle.ONE_UI -> {
            OneUIBottomNavBar(
                items = items,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                modifier = modifier,
                backdrop = backdrop
            )
        }

        UiStyle.MATERIAL1 -> {
            Material1BottomNavBar(
                items = items,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                modifier = modifier
            )
        }

        UiStyle.MATERIAL -> {
            MaterialShortNavigationBar(modifier = modifier) {
                items.forEachIndexed { index, item ->
                    MaterialShortNavigationBarItem(
                        selected = index == selectedIndex,
                        onClick = { onSelect(index) },
                        icon = {
                            MaterialIcon(
                                imageVector = item.icon,
                                contentDescription = item.label
                            )
                        },
                        label = {
                            MaterialText(
                                text = item.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AppSideNavRail(
    items: List<AppNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onExpandedChange: (Boolean) -> Unit = {},
    onOpenSettings: (() -> Unit)? = null,
    backdrop: AppBackdropHolder? = null
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val railState = rememberNavigationRailState(initialValue = NavigationRailValue.Collapsed)
            MiuixNavigationRail(
                state = railState,
                modifier = modifier.fillMaxHeight(),
                color = MiuixTheme.colorScheme.surface,
                showDivider = true
            ) {
                items.forEachIndexed { index, item ->
                    MiuixNavigationRailItem(
                        selected = index == selectedIndex,
                        onClick = { onSelect(index) },
                        icon = item.icon,
                        label = item.label
                    )
                }
            }
        }

        UiStyle.ONE_UI -> {
            OneUISideNavRail(
                items = items,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                modifier = modifier,
                expanded = expanded,
                onExpandedChange = onExpandedChange,
                onOpenSettings = onOpenSettings,
                backdrop = backdrop
            )
        }

        UiStyle.MATERIAL1 -> {
            Material1SideNavRail(
                items = items,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                modifier = modifier
            )
        }

        UiStyle.MATERIAL -> {
            MaterialNavigationRail(
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = modifier.fillMaxHeight()
            ) {
                Spacer(modifier = Modifier.weight(1f))
                items.forEachIndexed { index, item ->
                    MaterialNavigationRailItem(
                        selected = index == selectedIndex,
                        onClick = { onSelect(index) },
                        icon = {
                            MaterialIcon(
                                imageVector = item.icon,
                                contentDescription = item.label
                            )
                        },
                        label = { MaterialText(item.label) }
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

internal fun computeMiuixFloatingNavMaxWidthDp(itemCount: Int): Float =
    (itemCount * 76f).coerceIn(220f, 440f)

/**
 * Frosted floating capsule bottom bar for [UiStyle.MIUIX].
 *
 * Replaces upstream `FloatingNavigationBarItem` (which omits visible text and only passes `label`
 * as `contentDescription`) with an equal-weight icon-plus-label capsule so labels stay visible and
 * unclipped on narrow displays such as foldable cover screens.
 */
@Composable
private fun MiuixFloatingBottomNavBar(
    items: List<AppNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    backdrop: AppBackdropHolder? = null
) {
    if (items.isEmpty()) return

    val blurActive = backdrop?.isActive == true
    val cornerRadius = FloatingToolbarDefaults.CornerRadius
    val pillShape = RoundedCornerShape(cornerRadius)
    val navBarBottomPadding = WindowInsets.navigationBars
        .only(WindowInsetsSides.Bottom)
        .asPaddingValues()
        .calculateBottomPadding()
    val captionBarBottomPadding = WindowInsets.captionBar
        .only(WindowInsetsSides.Bottom)
        .asPaddingValues()
        .calculateBottomPadding()
    val animatedCaptionBarHeight by animateDpAsState(
        targetValue = if (captionBarBottomPadding > 0.dp) captionBarBottomPadding else 0.dp,
        animationSpec = tween(durationMillis = 300),
        label = "miuixFloatingNavCaptionHeight"
    )
    val bottomSpacing = (if (navBarBottomPadding > 0.dp) 16.dp else 24.dp) +
        navBarBottomPadding + animatedCaptionBarHeight
    val maxPillWidth = computeMiuixFloatingNavMaxWidthDp(items.size).dp
    val baseContentColor = MiuixTheme.colorScheme.onSurfaceContainer

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = bottomSpacing),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = maxPillWidth)
                .fillMaxWidth()
                .height(62.dp)
                .then(
                    if (blurActive) {
                        Modifier.appGlassPill(
                            backdrop = backdrop,
                            shape = pillShape,
                            tier = GlassHighlightTier.MIDDLE,
                            blurRadius = 26f
                        )
                    } else {
                        Modifier
                            .shadow(
                                elevation = FloatingNavigationBarDefaults.ShadowElevation,
                                shape = pillShape
                            )
                            .clip(pillShape)
                            .background(MiuixTheme.colorScheme.surfaceContainer)
                            .border(
                                width = 0.75.dp,
                                color = MiuixTheme.colorScheme.dividerLine,
                                shape = pillShape
                            )
                    }
                )
                .pointerInput(Unit) {
                    detectTapGestures { /* Consume touches inside capsule bounds */ }
                }
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val interactionSource = remember { MutableInteractionSource() }
                val isPressed by interactionSource.collectIsPressedAsState()
                val targetTint = when {
                    selected && isPressed -> baseContentColor.copy(alpha = 0.65f)
                    selected -> baseContentColor
                    isPressed -> baseContentColor.copy(alpha = 0.42f)
                    else -> baseContentColor.copy(alpha = 0.58f)
                }
                val tint by animateColorAsState(
                    targetValue = targetTint,
                    animationSpec = tween(durationMillis = 160),
                    label = "miuixFloatingNavTint"
                )
                val indicatorColor by animateColorAsState(
                    targetValue = if (selected) {
                        baseContentColor.copy(alpha = if (blurActive) 0.14f else 0.09f)
                    } else {
                        Color.Transparent
                    },
                    animationSpec = tween(durationMillis = 160),
                    label = "miuixFloatingNavIndicator"
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(indicatorColor)
                        .selectable(
                            selected = selected,
                            onClick = { onSelect(index) },
                            role = Role.Tab,
                            interactionSource = interactionSource,
                            indication = null
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Image(
                        imageVector = item.icon,
                        // Decorative: visible label below already identifies the tab.
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(tint),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    MiuixText(
                        text = item.label,
                        color = tint,
                        textAlign = TextAlign.Center,
                        fontSize = 11.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }
            }
        }
    }
}
