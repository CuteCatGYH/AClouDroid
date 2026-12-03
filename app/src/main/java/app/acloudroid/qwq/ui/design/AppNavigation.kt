package app.acloudroid.qwq.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.NavigationBar as MaterialNavigationBar
import androidx.compose.material3.NavigationBarItem as MaterialNavigationBarItem
import androidx.compose.material3.NavigationRail as MaterialNavigationRail
import androidx.compose.material3.NavigationRailItem as MaterialNavigationRailItem
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar as MiuixFloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarDefaults
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem as MiuixFloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.FloatingToolbarDefaults
import top.yukonga.miuix.kmp.basic.NavigationBar as MiuixNavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarItem as MiuixNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationRail as MiuixNavigationRail
import top.yukonga.miuix.kmp.basic.NavigationRailItem as MiuixNavigationRailItem
import top.yukonga.miuix.kmp.basic.NavigationRailValue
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
                val cornerRadius = FloatingToolbarDefaults.CornerRadius
                // Wrap in Box so caller alignment modifiers (e.g. BoxScope.align(BottomCenter))
                // apply to the outer slot while FloatingNavigationBar's `modifier` targets the pill.
                Box(modifier = modifier) {
                    MiuixFloatingNavigationBar(
                        color = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surfaceContainer,
                        cornerRadius = cornerRadius,
                        shadowElevation = if (blurActive) 0.dp else FloatingNavigationBarDefaults.ShadowElevation,
                        modifier = if (blurActive) {
                            Modifier.appGlassPill(
                                backdrop = backdrop,
                                shape = RoundedCornerShape(cornerRadius),
                                tier = GlassHighlightTier.MIDDLE,
                                blurRadius = 26f
                            )
                        } else {
                            Modifier
                        }
                    ) {
                        items.forEachIndexed { index, item ->
                            MiuixFloatingNavigationBarItem(
                                selected = index == selectedIndex,
                                onClick = { onSelect(index) },
                                icon = item.icon,
                                label = item.label
                            )
                        }
                    }
                }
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

        UiStyle.MATERIAL -> {
            MaterialNavigationBar(modifier = modifier) {
                items.forEachIndexed { index, item ->
                    MaterialNavigationBarItem(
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

        UiStyle.MATERIAL -> {
            MaterialNavigationRail(modifier = modifier.fillMaxHeight()) {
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
