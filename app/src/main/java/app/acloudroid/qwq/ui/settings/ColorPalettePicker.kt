package app.acloudroid.qwq.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppSegmentedTabs
import app.acloudroid.qwq.ui.design.AppTextField
import app.acloudroid.qwq.ui.theme.AppColorPalette
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.ThemeMode
import app.acloudroid.qwq.ui.theme.UiStyle

private enum class CustomColorInputMode {
    HEX,
    RGB
}

/**
 * Tri-tone circular swatch grid inspired by Material 3 / PiliPlus color pickers.
 *
 * Each tile shows a rounded square container tinted by the palette's own surface with a
 * three-sector circle (`primary` top semicircle, `tertiary` bottom-left quarter,
 * `primaryContainer` bottom-right quarter) and a concise name underneath.
 *
 * Tapping [AppColorPalette.CUSTOM] opens a HEX / RGB color dialog that live-previews the entered
 * color both inside the dialog and across the app theme before confirmation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPalettePicker(
    selectedPalette: AppColorPalette,
    customSeedArgb: Int,
    themeMode: ThemeMode,
    onSelect: (AppColorPalette) -> Unit,
    onSelectCustomColor: (Int) -> Unit,
    onPreviewCustomColor: (Int?) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val horizontalPadding = when (LocalUiStyle.current) {
        UiStyle.ONE_UI -> 20.dp
        UiStyle.MIUIX, UiStyle.MATERIAL, UiStyle.MATERIAL1 -> 16.dp
    }
    var showCustomDialog by remember { mutableStateOf(false) }

    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppColorPalette.entries.forEach { palette ->
            val selected = palette == selectedPalette
            ColorPaletteSwatch(
                palette = palette,
                customSeedArgb = customSeedArgb,
                darkTheme = darkTheme,
                selected = selected,
                onClick = {
                    if (palette == AppColorPalette.CUSTOM) {
                        showCustomDialog = true
                    } else {
                        onSelect(palette)
                    }
                }
            )
        }
    }

    if (showCustomDialog) {
        CustomColorInputDialog(
            initialArgb = customSeedArgb,
            darkTheme = darkTheme,
            onPreviewColor = onPreviewCustomColor,
            onDismiss = {
                showCustomDialog = false
                onPreviewCustomColor(null)
            },
            onConfirm = { argb ->
                showCustomDialog = false
                onSelectCustomColor(argb)
            }
        )
    }
}

@Composable
private fun ColorPaletteSwatch(
    palette: AppColorPalette,
    customSeedArgb: Int,
    darkTheme: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    val preview = remember(palette, darkTheme, if (palette == AppColorPalette.CUSTOM) customSeedArgb else 0) {
        palette.resolveColorScheme(darkTheme, customSeedArgb)
    }
    val tileShape = RoundedCornerShape(14.dp)

    Column(
        modifier = Modifier
            .width(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(tileShape)
                .background(preview.surfaceContainerHigh)
                .then(
                    if (selected) {
                        Modifier.border(
                            width = 2.dp,
                            color = preview.primary,
                            shape = tileShape
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            TriToneCircle(scheme = preview, size = 34.dp)

            if (selected) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(preview.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = preview.primary,
                        modifier = Modifier.size(13.dp)
                    )
                }
            } else if (palette == AppColorPalette.CUSTOM) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(preview.surface.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = null,
                        tint = preview.primary,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))

        Text(
            text = stringResource(palette.labelRes),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun TriToneCircle(
    scheme: ColorScheme,
    size: Dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val diameter = this.size.minDimension
        val topLeft = Offset((this.size.width - diameter) / 2f, (this.size.height - diameter) / 2f)
        val arcSize = Size(diameter, diameter)

        // Top semicircle: primary
        drawArc(
            color = scheme.primary,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = topLeft,
            size = arcSize
        )
        // Bottom-left quarter: tertiary
        drawArc(
            color = scheme.tertiary,
            startAngle = 90f,
            sweepAngle = 90f,
            useCenter = true,
            topLeft = topLeft,
            size = arcSize
        )
        // Bottom-right quarter: primaryContainer
        drawArc(
            color = scheme.primaryContainer,
            startAngle = 0f,
            sweepAngle = 90f,
            useCenter = true,
            topLeft = topLeft,
            size = arcSize
        )
    }
}

@Composable
fun CustomColorInputDialog(
    initialArgb: Int,
    darkTheme: Boolean,
    onPreviewColor: (Int?) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val (initR, initG, initB) = remember(initialArgb) { AppColorPalette.extractRgb(initialArgb) }
    var inputMode by remember { mutableStateOf(CustomColorInputMode.HEX) }
    var hexInput by remember(initialArgb) {
        mutableStateOf(AppColorPalette.formatHexColor(initialArgb))
    }
    var rInput by remember(initialArgb) { mutableStateOf(initR.toString()) }
    var gInput by remember(initialArgb) { mutableStateOf(initG.toString()) }
    var bInput by remember(initialArgb) { mutableStateOf(initB.toString()) }
    var lastValidArgb by remember(initialArgb) { mutableStateOf(initialArgb) }

    val parsedArgb = remember(inputMode, hexInput, rInput, gInput, bInput) {
        when (inputMode) {
            CustomColorInputMode.HEX -> AppColorPalette.parseHexColorArgb(hexInput)
            CustomColorInputMode.RGB -> AppColorPalette.parseRgbColorArgb(rInput, gInput, bInput)
        }
    }

    LaunchedEffect(parsedArgb) {
        if (parsedArgb != null) {
            lastValidArgb = parsedArgb
            onPreviewColor(parsedArgb)
        }
    }

    // Always restore original theme if the dialog leaves composition for any reason
    // (cancel, scrim tap, system back, configuration change).
    DisposableEffect(Unit) {
        onDispose {
            onPreviewColor(null)
        }
    }

    val previewArgb = parsedArgb ?: lastValidArgb
    val previewScheme = remember(previewArgb, darkTheme) {
        AppColorPalette.CUSTOM.resolveColorScheme(darkTheme, previewArgb)
    }

    val submit: () -> Unit = {
        parsedArgb?.let(onConfirm)
    }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.palette_custom_dialog_title),
        confirmText = stringResource(R.string.action_confirm),
        onConfirm = submit,
        confirmEnabled = parsedArgb != null,
        dismissText = stringResource(R.string.action_cancel),
        onDismiss = onDismiss
    ) {
        // Live preview card: raw seed swatch + generated tri-tone theme swatch + synced HEX & RGB values
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(previewScheme.surfaceContainerHigh)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(previewArgb))
                    .border(
                        width = 1.dp,
                        color = previewScheme.outlineVariant,
                        shape = RoundedCornerShape(12.dp)
                    )
            )
            TriToneCircle(scheme = previewScheme, size = 44.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = AppColorPalette.formatHexColor(previewArgb),
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = previewScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = AppColorPalette.formatRgbColor(previewArgb),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = previewScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        AppSegmentedTabs(
            tabs = listOf(
                stringResource(R.string.palette_custom_mode_hex),
                stringResource(R.string.palette_custom_mode_rgb)
            ),
            selectedIndex = inputMode.ordinal,
            onSelect = { index ->
                val target = CustomColorInputMode.entries[index]
                if (target != inputMode) {
                    val syncArgb = parsedArgb ?: lastValidArgb
                    when (target) {
                        CustomColorInputMode.HEX -> {
                            hexInput = AppColorPalette.formatHexColor(syncArgb)
                        }
                        CustomColorInputMode.RGB -> {
                            val (r, g, b) = AppColorPalette.extractRgb(syncArgb)
                            rInput = r.toString()
                            gInput = g.toString()
                            bInput = b.toString()
                        }
                    }
                    inputMode = target
                }
            },
            modifier = Modifier.fillMaxWidth(),
            height = 38.dp
        )

        Spacer(Modifier.height(12.dp))

        when (inputMode) {
            CustomColorInputMode.HEX -> {
                AppTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        val filtered = raw.filter {
                            it == '#' || it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'
                        }
                        if (filtered.length <= 9) {
                            hexInput = filtered.uppercase()
                        }
                    },
                    label = stringResource(R.string.palette_custom_hex_label),
                    placeholder = "#C3A4A0",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() })
                )
            }

            CustomColorInputMode.RGB -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppTextField(
                        value = rInput,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }
                            if (digits.length <= 3) rInput = digits
                        },
                        modifier = Modifier.weight(1f),
                        label = "R",
                        placeholder = "0-255",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        )
                    )
                    AppTextField(
                        value = gInput,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }
                            if (digits.length <= 3) gInput = digits
                        },
                        modifier = Modifier.weight(1f),
                        label = "G",
                        placeholder = "0-255",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        )
                    )
                    AppTextField(
                        value = bInput,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }
                            if (digits.length <= 3) bInput = digits
                        },
                        modifier = Modifier.weight(1f),
                        label = "B",
                        placeholder = "0-255",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submit() })
                    )
                }
            }
        }

        if (parsedArgb == null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(
                    if (inputMode == CustomColorInputMode.HEX) {
                        R.string.palette_custom_hex_invalid
                    } else {
                        R.string.palette_custom_rgb_invalid
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
