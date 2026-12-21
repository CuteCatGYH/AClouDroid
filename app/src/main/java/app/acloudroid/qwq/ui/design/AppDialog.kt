package app.acloudroid.qwq.ui.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog as MaterialAlertDialog
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.ButtonDefaults as MaterialButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet as MaterialModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.OneUIMotion
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog

/**
 * Unified dialog supporting Material 3 [AlertDialog], Miuix [WindowDialog], and future One UI
 * bottom-anchored dialog.
 */
@Composable
fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    show: Boolean = true,
    contentKey: Any? = null,
    summary: String? = null,
    confirmText: String? = null,
    onConfirm: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    isDestructive: Boolean = false,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    useFilledConfirmInMaterial: Boolean = false,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val rootBackdrop = LocalRootBackdrop.current
            val useGlassOverlay = LocalHasRootMiuixScaffold.current && rootBackdrop?.isActive == true
            val dialogContent: @Composable () -> Unit = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (content != null) {
                        // Give scrollable/tall dialog bodies bounded weight so the bottom action
                        // buttons (e.g. NativeUploadDialog 取消/登录) are never pushed off-screen.
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .fillMaxWidth()
                        ) {
                            content()
                        }
                    }
                    if (confirmText != null || dismissText != null) {
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (dismissText != null) {
                                MiuixTextButton(
                                    text = dismissText,
                                    onClick = { (onDismiss ?: onDismissRequest)() },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (dismissText != null && confirmText != null) {
                                Spacer(Modifier.width(16.dp))
                            }
                            if (confirmText != null && onConfirm != null) {
                                val colors = if (isDestructive) {
                                    MiuixButtonDefaults.textButtonColorsPrimary(
                                        color = MiuixTheme.colorScheme.error,
                                        textColor = MiuixTheme.colorScheme.onError
                                    )
                                } else {
                                    MiuixButtonDefaults.textButtonColorsPrimary()
                                }
                                MiuixTextButton(
                                    text = confirmText,
                                    onClick = onConfirm,
                                    enabled = confirmEnabled,
                                    colors = colors,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
            if (useGlassOverlay) {
                // OverlayDialog portals its content lambda into the root MiuixPopupHost via
                // DialogState.content (structuralEqualityPolicy). Compose compiles @Composable
                // lambdas as singleton ComposableLambdaImpl instances updated in-place, so
                // `state.content = latestContent` short-circuits on reference equality and
                // never recomposes the dialog when outer parameters change (e.g. stepping to
                // the next review candidate). Routing through a neverEqualPolicy() MutableState
                // forces the root popup host to recompose whenever AppAlertDialog recomposes.
                val liveContent = remember { mutableStateOf(dialogContent, neverEqualPolicy()) }
                SideEffect {
                    // Reference contentKey so Compose never skips AppAlertDialog when dynamic
                    // dialog content changes while outer parameters stay identical.
                    @Suppress("UNUSED_EXPRESSION")
                    contentKey
                    liveContent.value = dialogContent
                }
                OverlayDialog(
                    show = show,
                    modifier = modifier.appGlassOverlay(
                        backdrop = rootBackdrop,
                        shape = RoundedCornerShape(28.dp)
                    ),
                    title = title,
                    summary = summary,
                    backgroundColor = Color.Transparent,
                    onDismissRequest = onDismissRequest,
                    content = { liveContent.value.invoke() }
                )
            } else {
                WindowDialog(
                    show = show,
                    modifier = modifier,
                    title = title,
                    summary = summary,
                    onDismissRequest = onDismissRequest,
                    content = dialogContent
                )
            }
        }

        UiStyle.ONE_UI -> {
            if (!show) return
            OneUIAlertDialog(
                onDismissRequest = onDismissRequest,
                title = title,
                modifier = modifier,
                summary = summary,
                confirmText = confirmText,
                onConfirm = onConfirm,
                confirmEnabled = confirmEnabled,
                isDestructive = isDestructive,
                dismissText = dismissText,
                onDismiss = onDismiss,
                content = content
            )
        }

        UiStyle.MATERIAL1 -> {
            if (!show) return
            Material1AlertDialog(
                onDismissRequest = onDismissRequest,
                title = title,
                modifier = modifier,
                summary = summary,
                confirmText = confirmText,
                onConfirm = onConfirm,
                confirmEnabled = confirmEnabled,
                isDestructive = isDestructive,
                dismissText = dismissText,
                onDismiss = onDismiss,
                content = content
            )
        }

        UiStyle.MATERIAL -> {
            if (!show) return
            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
            MaterialAlertDialog(
                onDismissRequest = onDismissRequest,
                modifier = modifier,
                shape = RoundedCornerShape(28.dp),
                title = {
                    Text(
                        text = title,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (!summary.isNullOrBlank()) {
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (content != null) {
                                Spacer(Modifier.height(12.dp))
                            }
                        }
                        if (content != null) {
                            content()
                        }
                    }
                },
                confirmButton = {
                    if (confirmText != null && onConfirm != null) {
                        if (useFilledConfirmInMaterial) {
                            MaterialButton(
                                onClick = onConfirm,
                                shapes = MaterialButtonDefaults.shapes(),
                                enabled = confirmEnabled,
                                colors = if (isDestructive) {
                                    MaterialButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    )
                                } else {
                                    MaterialButtonDefaults.buttonColors()
                                }
                            ) {
                                Text(confirmText)
                            }
                        } else {
                            MaterialTextButton(
                                onClick = onConfirm,
                                shapes = MaterialButtonDefaults.shapes(),
                                enabled = confirmEnabled,
                                colors = if (isDestructive) {
                                    MaterialButtonDefaults.textButtonColors(
                                        contentColor = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    MaterialButtonDefaults.textButtonColors()
                                }
                            ) {
                                Text(confirmText)
                            }
                        }
                    }
                },
                dismissButton = if (dismissText != null) {
                    {
                        MaterialTextButton(
                            onClick = { (onDismiss ?: onDismissRequest)() },
                            shapes = MaterialButtonDefaults.shapes()
                        ) {
                            Text(dismissText)
                        }
                    }
                } else {
                    null
                }
            )
        }
    }
}

/**
 * Unified modal bottom sheet supporting Material 3 [ModalBottomSheet] and Miuix [WindowBottomSheet].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    show: Boolean = true,
    title: String? = null,
    skipPartiallyExpanded: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val rootBackdrop = LocalRootBackdrop.current
            val useGlassOverlay = LocalHasRootMiuixScaffold.current && rootBackdrop?.isActive == true
            if (useGlassOverlay) {
                val sheetContent: @Composable () -> Unit = {
                    Column(modifier = Modifier.fillMaxWidth(), content = content)
                }
                val liveSheetContent = remember { mutableStateOf(sheetContent, neverEqualPolicy()) }
                SideEffect { liveSheetContent.value = sheetContent }
                OverlayBottomSheet(
                    show = show,
                    modifier = modifier.appGlassOverlay(
                        backdrop = rootBackdrop,
                        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                    ),
                    title = title,
                    backgroundColor = Color.Transparent,
                    onDismissRequest = onDismissRequest
                ) {
                    liveSheetContent.value.invoke()
                }
            } else {
                WindowBottomSheet(
                    show = show,
                    modifier = modifier,
                    title = title,
                    onDismissRequest = onDismissRequest
                ) {
                    Column(modifier = Modifier.fillMaxWidth(), content = content)
                }
            }
        }

        UiStyle.ONE_UI -> {
            if (!show) return
            val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
            val sheetState = rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = if (skipPartiallyExpanded) {
                    setOf(SheetValue.Hidden, SheetValue.Expanded)
                } else {
                    setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
                }
            )
            MaterialModalBottomSheet(
                onDismissRequest = onDismissRequest,
                sheetState = sheetState,
                shape = RoundedCornerShape(
                    topStart = app.acloudroid.qwq.ui.theme.OneUITokens.DialogCornerRadius,
                    topEnd = app.acloudroid.qwq.ui.theme.OneUITokens.DialogCornerRadius
                ),
                containerColor = MaterialTheme.colorScheme.surfaceBright,
                scrimColor = Color.Black.copy(
                    alpha = if (isDark) OneUIMotion.DialogScrimAlphaDark else OneUIMotion.DialogScrimAlphaLight
                ),
                tonalElevation = 0.dp,
                modifier = modifier
            ) {
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp)
                    )
                }
                content()
            }
        }

        UiStyle.MATERIAL1 -> {
            if (!show) return
            Material1BottomSheet(
                onDismissRequest = onDismissRequest,
                modifier = modifier,
                title = title,
                skipPartiallyExpanded = skipPartiallyExpanded,
                content = content
            )
        }

        UiStyle.MATERIAL -> {
            if (!show) return
            val sheetState = rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = if (skipPartiallyExpanded) {
                    setOf(SheetValue.Hidden, SheetValue.Expanded)
                } else {
                    setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded)
                }
            )
            MaterialModalBottomSheet(
                onDismissRequest = onDismissRequest,
                sheetState = sheetState,
                modifier = modifier
            ) {
                content()
            }
        }
    }
}
