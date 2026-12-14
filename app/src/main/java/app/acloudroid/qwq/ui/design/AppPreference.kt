package app.acloudroid.qwq.ui.design

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch as MaterialSwitch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.OneUITokens
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference

@Composable
fun AppSwitchPreference(
    title: String,
    summary: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    startAction: (@Composable () -> Unit)? = null,
    bottomAction: (@Composable () -> Unit)? = null
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            SwitchPreference(
                checked = checked,
                onCheckedChange = onCheckedChange,
                title = title,
                summary = summary?.takeIf { it.isNotEmpty() },
                modifier = modifier,
                startAction = startAction,
                enabled = enabled,
                bottomAction = bottomAction
            )
        }

        UiStyle.ONE_UI -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = OneUITokens.ListItemMinHeight)
                    .then(
                        if (enabled) Modifier.clickable { onCheckedChange(!checked) }
                        else Modifier
                    )
                    .padding(horizontal = OneUITokens.CardInnerPadding, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (startAction != null) {
                    startAction()
                    Spacer(Modifier.width(14.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        }
                    )
                    if (!summary.isNullOrEmpty()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    bottomAction?.invoke()
                }
                Spacer(Modifier.width(16.dp))
                OneUISwitch(
                    checked = checked,
                    onCheckedChange = if (enabled) onCheckedChange else null,
                    enabled = enabled
                )
            }
        }

        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> {
            val isM1 = LocalUiStyle.current == UiStyle.MATERIAL1
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .then(
                        if (enabled) Modifier.clickable { onCheckedChange(!checked) }
                        else Modifier
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (startAction != null) {
                    startAction()
                    Spacer(Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        }
                    )
                    if (!summary.isNullOrEmpty()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    bottomAction?.invoke()
                }
                Spacer(Modifier.width(12.dp))
                if (isM1) {
                    Material1Switch(
                        checked = checked,
                        onCheckedChange = if (enabled) onCheckedChange else null,
                        enabled = enabled
                    )
                } else {
                    MaterialSwitch(
                        checked = checked,
                        onCheckedChange = if (enabled) onCheckedChange else null,
                        enabled = enabled
                    )
                }
            }
        }
    }
}

@Composable
fun AppActionPreference(
    title: String,
    summary: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showArrow: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            if (showArrow) {
                ArrowPreference(
                    title = title,
                    summary = summary.takeIf { it.isNotEmpty() },
                    modifier = modifier,
                    enabled = enabled,
                    endActions = { trailing?.invoke(this) },
                    onClick = onClick
                )
            } else {
                BasicComponent(
                    title = title,
                    summary = summary.takeIf { it.isNotEmpty() },
                    modifier = modifier,
                    enabled = enabled,
                    endActions = { trailing?.invoke(this) },
                    onClick = onClick
                )
            }
        }

        UiStyle.ONE_UI -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = OneUITokens.ListItemMinHeight)
                    .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(horizontal = OneUITokens.CardInnerPadding, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        }
                    )
                    if (summary.isNotEmpty()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                if (trailing != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
                }
                if (showArrow) {
                    Icon(
                        imageVector = AppIcons.chevronRight(),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> {
            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        }
                    )
                    if (summary.isNotEmpty()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                if (trailing != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
                }
                if (showArrow) {
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun <T> AppDropdownPreference(
    title: String,
    summary: String = "",
    currentLabel: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selectedValue: T? = null
) {
    when (LocalUiStyle.current) {
        UiStyle.MIUIX -> {
            val labels = remember(options) { options.map { it.second } }
            val matchedIndex = remember(options, selectedValue, currentLabel) {
                val byValue = if (selectedValue != null) {
                    options.indexOfFirst { it.first == selectedValue }
                } else {
                    -1
                }
                if (byValue >= 0) {
                    byValue
                } else {
                    options.indexOfFirst { it.second == currentLabel }.coerceAtLeast(0)
                }
            }
            val effectiveSummary = remember(summary, labels, matchedIndex, currentLabel) {
                val matchedLabel = labels.getOrNull(matchedIndex)
                if (matchedLabel != null && matchedLabel != currentLabel && currentLabel.isNotBlank()) {
                    if (summary.isNotBlank()) "$summary ($currentLabel)" else currentLabel
                } else {
                    summary.takeIf { it.isNotEmpty() }
                }
            }
            WindowDropdownPreference(
                items = labels,
                selectedIndex = matchedIndex,
                title = title,
                summary = effectiveSummary,
                modifier = modifier,
                enabled = enabled,
                onSelectedIndexChange = { index ->
                    options.getOrNull(index)?.let { (value, _) -> onSelect(value) }
                }
            )
        }

        UiStyle.ONE_UI -> {
            var expanded by remember { mutableStateOf(false) }

            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .heightIn(min = OneUITokens.ListItemMinHeight)
                    .then(if (enabled) Modifier.clickable { expanded = true } else Modifier)
                    .padding(horizontal = OneUITokens.CardInnerPadding, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        }
                    )
                    // One UI highlights the current dropdown choice in accent blue right beneath the title
                    Text(
                        text = currentLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        },
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    if (summary.isNotEmpty()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Box {
                    Spacer(Modifier.size(1.dp))
                    OneUIPopupMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false },
                        items = options.map { (value, label) ->
                            val isSelected = if (selectedValue != null) {
                                value == selectedValue
                            } else {
                                label == currentLabel
                            }
                            AppPopupMenuItem(
                                label = label,
                                selected = isSelected,
                                onClick = { onSelect(value) }
                            )
                        }
                    )
                }
            }
        }

        UiStyle.MATERIAL, UiStyle.MATERIAL1 -> {
            val isM1 = LocalUiStyle.current == UiStyle.MATERIAL1
            var expanded by remember { mutableStateOf(false) }

            Row(
                modifier = modifier
                    .fillMaxWidth()
                    .then(if (enabled) Modifier.clickable { expanded = true } else Modifier)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        }
                    )
                    if (summary.isNotEmpty()) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                // Anchor the popup menu to the trailing value + chevron box so Compose's
                // DropdownMenu aligns beneath the right-side trigger instead of the row's start edge.
                androidx.compose.foundation.layout.Box {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = currentLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (enabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            }
                        )
                        Icon(
                            imageVector = Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (isM1) {
                        Material1PopupMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false },
                            items = options.map { (value, label) ->
                                val isSelected = if (selectedValue != null) {
                                    value == selectedValue
                                } else {
                                    label == currentLabel
                                }
                                AppPopupMenuItem(
                                    label = label,
                                    selected = isSelected,
                                    onClick = { onSelect(value) }
                                )
                            }
                        )
                    } else {
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            options.forEach { (value, label) ->
                                val isSelected = if (selectedValue != null) {
                                    value == selectedValue
                                } else {
                                    label == currentLabel
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = label,
                                            color = if (isSelected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    },
                                    onClick = {
                                        expanded = false
                                        onSelect(value)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
