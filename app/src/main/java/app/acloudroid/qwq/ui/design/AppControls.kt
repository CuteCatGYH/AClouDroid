package app.acloudroid.qwq.ui.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.ButtonDefaults as MaterialButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator as MaterialCircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton as MaterialFilledTonalButton
import androidx.compose.material3.FloatingActionButton as MaterialFab
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.LinearProgressIndicator as MaterialLinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator as MaterialExpressiveLoadingIndicator
import androidx.compose.material3.LocalContentColor as MaterialLocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.OutlinedTextField as MaterialOutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Switch as MaterialSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TonalToggleButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.FloatingActionButton as MiuixFab
import top.yukonga.miuix.kmp.basic.FloatingActionButtonDefaults as MiuixFabDefaults
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator as MiuixInfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator as MiuixLinearProgressIndicator
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.PullToRefresh as MiuixPullToRefresh
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour as MiuixTabRowWithContour
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.overlay.OverlayListPopup
import top.yukonga.miuix.kmp.theme.LocalContentColor as MiuixLocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowListPopup

@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> MiuixSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled
        )

        UiStyle.ONE_UI -> OneUISwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled
        )

        UiStyle.MATERIAL1 -> Material1Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled
        )

        UiStyle.MATERIAL -> MaterialSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppActionTooltip(
    label: String?,
    modifier: Modifier = Modifier,
    preferAbove: Boolean = false,
    content: @Composable () -> Unit
) {
    if (label.isNullOrBlank()) {
        Box(modifier = modifier) { content() }
        return
    }
    val uiStyle = LocalUiStyle.current
    val (containerColor, contentColor, tooltipShape) = when (uiStyle) {
        UiStyle.MIUIX -> {
            val mc = MiuixTheme.colorScheme
            val isDark = mc.surface.luminance() < 0.5f
            Triple(
                if (isDark) mc.surfaceContainerHighest else mc.onSurface.copy(alpha = 0.90f),
                if (isDark) mc.onSurface else mc.surface,
                RoundedCornerShape(10.dp)
            )
        }

        UiStyle.ONE_UI -> {
            val cs = MaterialTheme.colorScheme
            val isDark = cs.surface.luminance() < 0.5f
            Triple(
                if (isDark) cs.surfaceContainerHighest else cs.onSurface.copy(alpha = 0.90f),
                if (isDark) cs.onSurface else cs.surface,
                RoundedCornerShape(14.dp)
            )
        }

        UiStyle.MATERIAL1 -> {
            Triple(
                MaterialTheme.colorScheme.inverseSurface,
                MaterialTheme.colorScheme.inverseOnSurface,
                RoundedCornerShape(2.dp)
            )
        }

        UiStyle.MATERIAL -> {
            Triple(
                MaterialTheme.colorScheme.inverseSurface,
                MaterialTheme.colorScheme.inverseOnSurface,
                RoundedCornerShape(8.dp)
            )
        }
    }
    Box(modifier = modifier) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                positioning = if (preferAbove) TooltipAnchorPosition.Above else TooltipAnchorPosition.Below
            ),
            tooltip = {
                PlainTooltip(
                    shape = tooltipShape,
                    containerColor = containerColor,
                    contentColor = contentColor,
                    shadowElevation = 4.dp
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            },
            state = rememberTooltipState(),
            content = content
        )
    }
}

@Composable
fun AppIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tooltip: String? = null,
    tooltipPreferAbove: Boolean = false,
    content: @Composable () -> Unit
) {
    val buttonBody: @Composable (Modifier) -> Unit = { targetMod ->
        when (LocalUiStyle.current) {
            UiStyle.MIUIX -> {
                MiuixIconButton(
                    onClick = onClick,
                    modifier = targetMod,
                    enabled = enabled
                ) {
                    CompositionLocalProvider(
                        MaterialLocalContentColor provides MiuixTheme.colorScheme.onSurface
                    ) {
                        content()
                    }
                }
            }

            UiStyle.MATERIAL, UiStyle.ONE_UI, UiStyle.MATERIAL1 -> {
                MaterialIconButton(
                    onClick = onClick,
                    modifier = targetMod,
                    enabled = enabled,
                    content = content
                )
            }
        }
    }
    if (!tooltip.isNullOrBlank()) {
        AppActionTooltip(
            label = tooltip,
            modifier = modifier,
            preferAbove = tooltipPreferAbove
        ) {
            buttonBody(Modifier)
        }
    } else {
        buttonBody(modifier)
    }
}

@Composable
fun AppPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val colors = if (isDestructive) {
                MiuixButtonDefaults.buttonColorsPrimary(
                    color = MiuixTheme.colorScheme.error,
                    contentColor = MiuixTheme.colorScheme.onError
                )
            } else {
                MiuixButtonDefaults.buttonColorsPrimary()
            }
            MiuixButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                colors = colors
            ) {
                // Bridge Miuix's LocalContentColor into Material3's LocalContentColor so
                // Material3 Text / Icon children render white on primary/red buttons.
                CompositionLocalProvider(
                    MaterialLocalContentColor provides MiuixLocalContentColor.current
                ) {
                    content()
                }
            }
        }

        UiStyle.ONE_UI -> {
            MaterialButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                shape = CircleShape,
                colors = if (isDestructive) {
                    MaterialButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    MaterialButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                },
                content = content
            )
        }

        UiStyle.MATERIAL1 -> {
            // Classic Material 1 raised button: 2dp sharp corners + 2dp shadow elevation
            MaterialButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                shape = RoundedCornerShape(app.acloudroid.qwq.ui.theme.Material1Tokens.ButtonCornerRadius),
                elevation = MaterialButtonDefaults.buttonElevation(
                    defaultElevation = 2.dp,
                    pressedElevation = 8.dp
                ),
                colors = if (isDestructive) {
                    MaterialButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    MaterialButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                },
                content = content
            )
        }

        UiStyle.MATERIAL -> {
            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
            MaterialButton(
                onClick = onClick,
                shapes = MaterialButtonDefaults.shapes(),
                modifier = modifier,
                enabled = enabled,
                colors = if (isDestructive) {
                    MaterialButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    MaterialButtonDefaults.buttonColors()
                },
                content = content
            )
        }
    }
}

@Composable
fun AppSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    insideMargin: PaddingValues? = null,
    content: @Composable RowScope.() -> Unit
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            // Destructive actions in HyperOS/Miuix use vivid solid red with crisp white text
            // rather than the pale `#FDF6F4` errorContainer fill.
            val colors = if (isDestructive) {
                MiuixButtonDefaults.buttonColorsPrimary(
                    color = MiuixTheme.colorScheme.error,
                    contentColor = MiuixTheme.colorScheme.onError
                )
            } else {
                MiuixButtonDefaults.buttonColors()
            }
            MiuixButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                colors = colors,
                insideMargin = insideMargin ?: MiuixButtonDefaults.InsideMargin
            ) {
                CompositionLocalProvider(
                    MaterialLocalContentColor provides MiuixLocalContentColor.current
                ) {
                    content()
                }
            }
        }

        UiStyle.ONE_UI -> {
            if (isDestructive) {
                MaterialButton(
                    onClick = onClick,
                    modifier = modifier,
                    enabled = enabled,
                    shape = CircleShape,
                    colors = MaterialButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    content = content
                )
            } else {
                MaterialFilledTonalButton(
                    onClick = onClick,
                    modifier = modifier,
                    enabled = enabled,
                    shape = CircleShape,
                    colors = MaterialButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    content = content
                )
            }
        }

        UiStyle.MATERIAL1 -> {
            if (isDestructive) {
                MaterialOutlinedButton(
                    onClick = onClick,
                    modifier = modifier,
                    enabled = enabled,
                    shape = RoundedCornerShape(app.acloudroid.qwq.ui.theme.Material1Tokens.ButtonCornerRadius),
                    colors = MaterialButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    content = content
                )
            } else {
                MaterialButton(
                    onClick = onClick,
                    modifier = modifier,
                    enabled = enabled,
                    shape = RoundedCornerShape(app.acloudroid.qwq.ui.theme.Material1Tokens.ButtonCornerRadius),
                    elevation = MaterialButtonDefaults.buttonElevation(
                        defaultElevation = 2.dp,
                        pressedElevation = 6.dp
                    ),
                    colors = MaterialButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    content = content
                )
            }
        }

        UiStyle.MATERIAL -> {
            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
            if (isDestructive) {
                MaterialOutlinedButton(
                    onClick = onClick,
                    shapes = MaterialButtonDefaults.shapes(),
                    modifier = modifier,
                    enabled = enabled,
                    colors = MaterialButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    content = content
                )
            } else {
                MaterialFilledTonalButton(
                    onClick = onClick,
                    shapes = MaterialButtonDefaults.shapes(),
                    modifier = modifier,
                    enabled = enabled,
                    content = content
                )
            }
        }
    }
}

@Composable
fun AppTextActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            top.yukonga.miuix.kmp.basic.TextButton(
                text = text,
                onClick = onClick,
                modifier = modifier,
                enabled = enabled
            )
        }

        UiStyle.MATERIAL1 -> {
            val onM1Bar = LocalOnMaterial1AppBar.current
            val barFg = androidx.compose.material3.LocalContentColor.current
            MaterialTextButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                shape = RoundedCornerShape(app.acloudroid.qwq.ui.theme.Material1Tokens.ButtonCornerRadius),
                colors = if (onM1Bar) {
                    androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = barFg,
                        disabledContentColor = barFg.copy(alpha = 0.45f)
                    )
                } else {
                    androidx.compose.material3.ButtonDefaults.textButtonColors()
                }
            ) {
                Text(text.uppercase())
            }
        }

        UiStyle.ONE_UI -> {
            MaterialTextButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled
            ) {
                Text(text)
            }
        }

        UiStyle.MATERIAL -> {
            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
            MaterialTextButton(
                onClick = onClick,
                shapes = MaterialButtonDefaults.shapes(),
                modifier = modifier,
                enabled = enabled
            ) {
                Text(text)
            }
        }
    }
}

@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    placeholder: String = "",
    enabled: Boolean = true,
    singleLine: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: @Composable (() -> Unit)? = null
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            MiuixTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = modifier.fillMaxWidth(),
                label = label.ifEmpty { placeholder },
                useLabelAsPlaceholder = label.isEmpty() && placeholder.isNotEmpty(),
                enabled = enabled,
                singleLine = singleLine,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                visualTransformation = visualTransformation,
                trailingIcon = trailingIcon
            )
        }

        UiStyle.ONE_UI -> {
            androidx.compose.material3.TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = modifier.fillMaxWidth(),
                label = if (label.isNotEmpty()) ({ Text(label) }) else null,
                placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder) }) else null,
                enabled = enabled,
                singleLine = singleLine,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                visualTransformation = visualTransformation,
                trailingIcon = trailingIcon,
                shape = RoundedCornerShape(16.dp),
                colors = androidx.compose.material3.TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent
                )
            )
        }

        UiStyle.MATERIAL1 -> {
            // Classic Material 1 underlined text field (transparent box + crisp primary underline)
            androidx.compose.material3.TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = modifier.fillMaxWidth(),
                label = if (label.isNotEmpty()) ({ Text(label) }) else null,
                placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder) }) else null,
                enabled = enabled,
                singleLine = singleLine,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                visualTransformation = visualTransformation,
                trailingIcon = trailingIcon,
                shape = androidx.compose.ui.graphics.RectangleShape,
                colors = androidx.compose.material3.TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = MaterialTheme.colorScheme.primary,
                    unfocusedIndicatorColor = MaterialTheme.colorScheme.outline
                )
            )
        }

        UiStyle.MATERIAL -> {
            MaterialOutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = modifier.fillMaxWidth(),
                label = if (label.isNotEmpty()) ({ Text(label) }) else null,
                placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder) }) else null,
                enabled = enabled,
                singleLine = singleLine,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                visualTransformation = visualTransformation,
                trailingIcon = trailingIcon
            )
        }
    }
}

@Composable
fun AppFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    contentColor: Color? = null,
    minSize: Dp? = null,
    useGlass: Boolean = false,
    backdrop: AppBackdropHolder? = LocalPageBackdrop.current,
    tooltip: String? = null,
    tooltipPreferAbove: Boolean = true,
    content: @Composable () -> Unit
) {
    val fabBody: @Composable (Modifier) -> Unit = { targetMod ->
        when (LocalUiStyle.current) {
            UiStyle.MIUIX -> {
                val resolvedBg = containerColor ?: MiuixTheme.colorScheme.primary
                val resolvedFg = contentColor ?: MiuixTheme.colorScheme.onPrimary
                val glassActive = useGlass && backdrop?.isActive == true
                MiuixFab(
                    onClick = onClick,
                    modifier = targetMod.then(
                        if (glassActive) {
                            Modifier.appGlassPill(
                                backdrop = backdrop,
                                shape = CircleShape,
                                tier = GlassHighlightTier.SMALL,
                                blurRadius = 22f,
                                tintColor = containerColor
                            )
                        } else {
                            Modifier
                        }
                    ),
                    containerColor = if (glassActive) Color.Transparent else resolvedBg,
                    shadowElevation = if (glassActive) 0.dp else MiuixFabDefaults.ShadowElevation,
                    minWidth = minSize ?: 60.dp,
                    minHeight = minSize ?: 60.dp
                ) {
                    CompositionLocalProvider(
                        MiuixLocalContentColor provides resolvedFg,
                        MaterialLocalContentColor provides resolvedFg
                    ) {
                        content()
                    }
                }
            }

            UiStyle.ONE_UI -> {
                val resolvedBg = containerColor ?: MaterialTheme.colorScheme.primary
                val resolvedFg = contentColor ?: MaterialTheme.colorScheme.onPrimary
                val glassActive = useGlass && backdrop?.isActive == true
                MaterialFab(
                    onClick = onClick,
                    shape = CircleShape,
                    modifier = targetMod
                        .then(if (minSize != null) Modifier.size(minSize) else Modifier)
                        .then(
                            if (glassActive) {
                                Modifier.appGlassPill(
                                    backdrop = backdrop,
                                    shape = CircleShape,
                                    tier = GlassHighlightTier.SMALL,
                                    blurRadius = 22f,
                                    tintColor = containerColor
                                )
                            } else {
                                Modifier
                            }
                        ),
                    containerColor = if (glassActive) Color.Transparent else resolvedBg,
                    contentColor = resolvedFg,
                    elevation = if (glassActive) {
                        androidx.compose.material3.FloatingActionButtonDefaults.elevation(
                            defaultElevation = 0.dp,
                            pressedElevation = 0.dp,
                            focusedElevation = 0.dp,
                            hoveredElevation = 0.dp
                        )
                    } else {
                        androidx.compose.material3.FloatingActionButtonDefaults.elevation()
                    },
                    content = content
                )
            }

            UiStyle.MATERIAL1 -> {
                Material1Fab(
                    onClick = onClick,
                    modifier = targetMod,
                    containerColor = containerColor,
                    contentColor = contentColor,
                    minSize = minSize,
                    content = content
                )
            }

            UiStyle.MATERIAL -> {
                MaterialFab(
                    onClick = onClick,
                    modifier = targetMod.then(if (minSize != null) Modifier.size(minSize) else Modifier),
                    containerColor = containerColor ?: MaterialTheme.colorScheme.primaryContainer,
                    contentColor = contentColor ?: MaterialTheme.colorScheme.onPrimaryContainer,
                    content = content
                )
            }
        }
    }
    if (!tooltip.isNullOrBlank()) {
        AppActionTooltip(
            label = tooltip,
            modifier = modifier,
            preferAbove = tooltipPreferAbove
        ) {
            fabBody(Modifier)
        }
    } else {
        fabBody(modifier)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSegmentedTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
    compact: Boolean = false,
    onColoredBar: Boolean = false
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val mc = MiuixTheme.colorScheme
            val isDark = mc.surface.luminance() < 0.5f
            val trackColor = if (isDark) {
                mc.surfaceContainer
            } else {
                mc.surfaceContainerHighest
            }
            val selectedColor = if (isDark) {
                mc.secondaryContainer
            } else if (mc.surfaceContainer.luminance() > mc.surface.luminance()) {
                mc.surfaceContainer
            } else {
                mc.surface
            }
            // Miuix TabRowWithContour chains `Modifier.fillMaxWidth().then(modifier)` internally,
            // so a caller's `Modifier.width(...)` would be ignored unless constrained by a parent Box.
            Box(modifier = modifier) {
                MiuixTabRowWithContour(
                    tabs = tabs,
                    selectedTabIndex = selectedIndex,
                    onTabSelected = onSelect,
                    modifier = Modifier,
                    colors = TabRowDefaults.tabRowColors(
                        backgroundColor = trackColor,
                        selectedBackgroundColor = selectedColor,
                        contentColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        selectedContentColor = MiuixTheme.colorScheme.onSurface
                    ),
                    minWidth = if (compact) 36.dp else TabRowDefaults.TabRowWithContourMinWidth,
                    height = height,
                    cornerRadius = if (compact) 8.dp else TabRowDefaults.TabRowWithContourCornerRadius,
                    itemSpacing = if (compact) 2.dp else 5.dp
                )
            }
        }

        UiStyle.ONE_UI -> {
            OneUISegmentedTabs(
                tabs = tabs,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                modifier = modifier,
                height = height
            )
        }

        UiStyle.MATERIAL1 -> {
            Material1SegmentedTabs(
                tabs = tabs,
                selectedIndex = selectedIndex,
                onSelect = onSelect,
                modifier = modifier,
                height = height,
                onColoredBar = onColoredBar
            )
        }

        UiStyle.MATERIAL -> {
            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
            Box(modifier = modifier) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    tabs.forEachIndexed { index, label ->
                        val selected = index == selectedIndex
                        TonalToggleButton(
                            checked = selected,
                            onCheckedChange = { onSelect(index) },
                            shapes = when {
                                tabs.size == 1 -> ToggleButtonDefaults.shapesFor(height)
                                index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                index == tabs.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            contentPadding = if (compact) {
                                PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            } else {
                                PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = height)
                                .semantics { role = Role.Tab }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

data class AppPopupMenuItem(
    val label: String,
    val icon: ImageVector? = null,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val dividerBefore: Boolean = false,
    val onClick: () -> Unit
)

/**
 * Style-aware anchored popup menu: renders HyperOS [WindowListPopup] under [UiStyle.MIUIX]
 * and Material 3 [DropdownMenu] under [UiStyle.MATERIAL].
 */
@Composable
fun AppPopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<AppPopupMenuItem>,
    alignEnd: Boolean = true
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val rootBackdrop = LocalRootBackdrop.current
            val useGlassOverlay = LocalHasRootMiuixScaffold.current && rootBackdrop?.isActive == true
            val popupAlignment = if (alignEnd) {
                PopupPositionProvider.Align.TopEnd
            } else {
                PopupPositionProvider.Align.TopStart
            }
            if (useGlassOverlay) {
                val glassDropdownColors = DropdownDefaults.dropdownColors(
                    containerColor = Color.Transparent,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
                OverlayListPopup(
                    show = expanded,
                    alignment = popupAlignment,
                    onDismissRequest = onDismissRequest
                ) {
                    Box(
                        modifier = Modifier.appGlassOverlay(
                            backdrop = rootBackdrop,
                            shape = RoundedCornerShape(16.dp),
                            blurRadius = 28f
                        )
                    ) {
                        ListPopupColumn {
                            items.forEachIndexed { index, item ->
                                DropdownImpl(
                                    text = item.label,
                                    optionSize = items.size,
                                    isSelected = item.selected,
                                    index = index,
                                    dropdownColors = glassDropdownColors,
                                    enabled = item.enabled,
                                    onSelectedIndexChange = {
                                        if (item.enabled) {
                                            onDismissRequest()
                                            item.onClick()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            } else {
                WindowListPopup(
                    show = expanded,
                    alignment = popupAlignment,
                    onDismissRequest = onDismissRequest
                ) {
                    ListPopupColumn {
                        items.forEachIndexed { index, item ->
                            DropdownImpl(
                                text = item.label,
                                optionSize = items.size,
                                isSelected = item.selected,
                                index = index,
                                enabled = item.enabled,
                                onSelectedIndexChange = {
                                    if (item.enabled) {
                                        onDismissRequest()
                                        item.onClick()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        UiStyle.ONE_UI -> {
            OneUIPopupMenu(
                expanded = expanded,
                onDismissRequest = onDismissRequest,
                items = items
            )
        }

        UiStyle.MATERIAL1 -> {
            Material1PopupMenu(
                expanded = expanded,
                onDismissRequest = onDismissRequest,
                items = items
            )
        }

        UiStyle.MATERIAL -> {
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = onDismissRequest
            ) {
                items.forEach { item ->
                    if (item.dividerBefore) {
                        HorizontalDivider()
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = item.label,
                                color = if (item.selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        },
                        leadingIcon = item.icon?.let { vec ->
                            { Icon(imageVector = vec, contentDescription = null) }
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
    }
}

@Composable
fun AppCircularProgressIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    color: Color? = null
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            MiuixInfiniteProgressIndicator(
                modifier = modifier,
                size = size,
                color = color ?: MiuixTheme.colorScheme.primary
            )
        }

        UiStyle.ONE_UI -> {
            OneUILoadingIndicator(
                modifier = modifier,
                size = size,
                color = color
            )
        }

        UiStyle.MATERIAL1 -> {
            MaterialCircularProgressIndicator(
                modifier = modifier.size(size),
                color = color ?: app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current.accent,
                strokeCap = androidx.compose.ui.graphics.StrokeCap.Butt
            )
        }

        UiStyle.MATERIAL -> {
            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
            MaterialExpressiveLoadingIndicator(
                modifier = modifier.size((size * 1.28f).coerceAtLeast(22.dp)),
                color = color ?: MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
fun AppLinearProgressIndicator(
    modifier: Modifier = Modifier,
    progress: Float? = null
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            MiuixLinearProgressIndicator(
                modifier = modifier.fillMaxWidth(),
                progress = progress
            )
        }

        UiStyle.MATERIAL1 -> {
            val m1Accent = app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current.accent
            if (progress != null) {
                MaterialLinearProgressIndicator(
                    progress = { progress },
                    color = m1Accent,
                    trackColor = m1Accent.copy(alpha = 0.26f),
                    strokeCap = androidx.compose.ui.graphics.StrokeCap.Butt,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = modifier
                        .fillMaxWidth()
                        .height(4.dp)
                )
            } else {
                MaterialLinearProgressIndicator(
                    color = m1Accent,
                    trackColor = m1Accent.copy(alpha = 0.26f),
                    strokeCap = androidx.compose.ui.graphics.StrokeCap.Butt,
                    modifier = modifier
                        .fillMaxWidth()
                        .height(4.dp)
                )
            }
        }

        UiStyle.ONE_UI -> {
            if (progress != null) {
                MaterialLinearProgressIndicator(
                    progress = { progress },
                    modifier = modifier
                        .fillMaxWidth()
                        .height(4.dp)
                )
            } else {
                MaterialLinearProgressIndicator(
                    modifier = modifier
                        .fillMaxWidth()
                        .height(3.dp)
                )
            }
        }

        UiStyle.MATERIAL -> {
            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
            if (progress != null) {
                LinearWavyProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = modifier.fillMaxWidth()
                )
            } else {
                LinearWavyProgressIndicator(
                    modifier = modifier.fillMaxWidth()
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    indicatorTopOffset: Dp = 0.dp,
    materialState: PullToRefreshState = rememberPullToRefreshState(),
    materialIndicator: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val uiStyle = LocalUiStyle.current
    when (uiStyle) {
        UiStyle.MIUIX -> {
            val ptrTexts = listOf(
                androidx.compose.ui.res.stringResource(app.acloudroid.qwq.R.string.photos_ptr_pull),
                androidx.compose.ui.res.stringResource(app.acloudroid.qwq.R.string.photos_ptr_release),
                androidx.compose.ui.res.stringResource(app.acloudroid.qwq.R.string.photos_ptr_syncing),
                androidx.compose.ui.res.stringResource(app.acloudroid.qwq.R.string.photos_ptr_syncing),
            )
            MiuixPullToRefresh(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                contentPadding = PaddingValues(top = indicatorTopOffset),
                refreshTexts = ptrTexts,
                modifier = modifier,
                content = content
            )
        }

        UiStyle.ONE_UI, UiStyle.MATERIAL, UiStyle.MATERIAL1 -> {
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                state = materialState,
                indicator = materialIndicator ?: {
                    val indicatorModifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = indicatorTopOffset)
                    if (uiStyle == UiStyle.ONE_UI) {
                        PullToRefreshDefaults.IndicatorBox(
                            state = materialState,
                            isRefreshing = isRefreshing,
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = indicatorModifier
                        ) {
                            if (isRefreshing) {
                                OneUILoadingIndicator(
                                    size = 20.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            } else {
                                MaterialCircularProgressIndicator(
                                    progress = { materialState.distanceFraction.coerceIn(0f, 1f) },
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    } else if (uiStyle == UiStyle.MATERIAL) {
                        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                        PullToRefreshDefaults.LoadingIndicator(
                            state = materialState,
                            isRefreshing = isRefreshing,
                            modifier = indicatorModifier
                        )
                    } else {
                        PullToRefreshDefaults.Indicator(
                            state = materialState,
                            isRefreshing = isRefreshing,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = indicatorModifier
                        )
                    }
                },
                modifier = modifier
            ) {
                content()
            }
        }
    }
}
