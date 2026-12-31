package app.acloudroid.qwq.ui.settings

import android.os.Build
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.design.AppBackdropHolder
import app.acloudroid.qwq.ui.design.appGlassPill

internal fun iconForSubmenu(submenu: SettingsSubmenu): ImageVector = when (submenu) {
    SettingsSubmenu.APPEARANCE -> Icons.Outlined.Palette
    SettingsSubmenu.NAVIGATION -> Icons.Outlined.SpaceDashboard
    SettingsSubmenu.AUTO_BACKUP -> Icons.Outlined.CloudUpload
    SettingsSubmenu.PHOTOS_LIBRARY -> Icons.Outlined.PhotoLibrary
    SettingsSubmenu.DRIVE -> Icons.Outlined.Folder
    SettingsSubmenu.REMINDERS -> Icons.Outlined.CheckCircle
    SettingsSubmenu.ICLOUD_STORAGE -> Icons.Outlined.CloudQueue
    SettingsSubmenu.CALENDAR_SYNC -> Icons.Outlined.CalendarMonth
    SettingsSubmenu.CONTACTS_SYNC -> Icons.Outlined.Contacts
    SettingsSubmenu.ADVANCED -> Icons.Outlined.Tune
    SettingsSubmenu.ABOUT -> Icons.Outlined.Info
}

internal fun iconForDirectItem(item: SettingsItem): ImageVector = when (item) {
    SettingsItem.CLOUD_MEDIA_PROVIDER -> Icons.Outlined.PermMedia
    SettingsItem.ICLOUD_WEB -> Icons.Outlined.Language
    SettingsItem.REPLAY_OOBE -> Icons.Outlined.AutoAwesome
    else -> Icons.Outlined.Tune
}

/**
 * Pill-shaped search bar for the settings directory.
 * When [glassBackdrop] is active (e.g. One UI floating bottom search pill), renders with
 * real-time frosted glass + specular rim highlight via [appGlassPill].
 */
@Composable
internal fun SettingsSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    glassBackdrop: AppBackdropHolder? = null,
    placeholderText: String = stringResource(R.string.settings_search_placeholder)
) {
    val isMaterial1 = app.acloudroid.qwq.ui.theme.LocalUiStyle.current == app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL1
    val pillShape = if (isMaterial1) RoundedCornerShape(2.dp) else RoundedCornerShape(24.dp)
    val useGlass = !isMaterial1 && glassBackdrop?.isActive == true
    val containerColor = if (isMaterial1) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = MaterialTheme.colorScheme.onSurface
    val hintColor = MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .then(
                when {
                    useGlass -> Modifier.appGlassPill(
                        backdrop = glassBackdrop,
                        shape = pillShape
                    )
                    isMaterial1 -> {
                        val isDark = app.acloudroid.qwq.ui.theme.LocalMaterial1Colors.current.isDark
                        Modifier
                            .shadow(3.dp, pillShape)
                            .clip(pillShape)
                            .background(containerColor)
                            .border(
                                0.5.dp,
                                Color.Black.copy(alpha = if (isDark) 0.28f else 0.10f),
                                pillShape
                            )
                    }
                    else -> Modifier
                        .clip(pillShape)
                        .background(containerColor)
                }
            )
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = hintColor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = placeholderText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = hintColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = contentColor),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = hintColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Sectioned top-level settings directory modeled after MD3Music's categorized settings:
 * primary-tinted section headers, soft dividers between sections, leading accent icons,
 * bold titles, short subtitles, and direct single-action items kept inline.
 */
@Composable
internal fun SettingsTopLevelDirectory(
    selectedSubmenu: SettingsSubmenu?,
    highlightSelection: Boolean,
    icloudWebUrl: String,
    storageSummarySubtitle: String? = null,
    onSelectSubmenu: (SettingsSubmenu) -> Unit,
    onInvokeDirectItem: (SettingsItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SettingsCatalog.sections.forEachIndexed { sectionIndex, spec ->
            if (sectionIndex > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
            }
            Text(
                text = stringResource(spec.section.titleRes),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 6.dp)
            )

            spec.entries.forEach { entry ->
                when (entry) {
                    is SettingsTopEntry.Submenu -> {
                        val submenu = entry.submenu
                        val rowSubtitle = if (submenu == SettingsSubmenu.ICLOUD_STORAGE) {
                            storageSummarySubtitle ?: stringResource(submenu.subtitleRes)
                        } else {
                            stringResource(submenu.subtitleRes)
                        }
                        SettingsDirectoryRow(
                            icon = iconForSubmenu(submenu),
                            title = stringResource(submenu.titleRes),
                            subtitle = rowSubtitle,
                            selected = highlightSelection && selectedSubmenu == submenu,
                            trailingIcon = Icons.Rounded.ChevronRight,
                            onClick = { onSelectSubmenu(submenu) }
                        )
                    }

                    is SettingsTopEntry.DirectItem -> {
                        when (entry.item) {
                            SettingsItem.CLOUD_MEDIA_PROVIDER -> {
                                val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                val descRes = when {
                                    !supported -> R.string.settings_item_cloud_media_desc_req
                                    app.acloudroid.qwq.BuildConfig.ENABLE_SHIZUKU -> R.string.settings_item_cloud_media_desc_shizuku
                                    else -> R.string.settings_item_cloud_media_desc_play
                                }
                                SettingsDirectoryRow(
                                    icon = iconForDirectItem(entry.item),
                                    title = stringResource(R.string.settings_item_cloud_media),
                                    subtitle = stringResource(descRes),
                                    enabled = supported,
                                    trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                                    onClick = { onInvokeDirectItem(entry.item) }
                                )
                            }

                            SettingsItem.ICLOUD_WEB -> {
                                SettingsDirectoryRow(
                                    icon = iconForDirectItem(entry.item),
                                    title = stringResource(R.string.settings_group_quick_access),
                                    subtitle = icloudWebUrl,
                                    trailingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                                    onClick = { onInvokeDirectItem(entry.item) }
                                )
                            }

                            SettingsItem.REPLAY_OOBE -> {
                                SettingsDirectoryRow(
                                    icon = iconForDirectItem(entry.item),
                                    title = stringResource(R.string.settings_item_replay_oobe),
                                    subtitle = stringResource(R.string.settings_item_replay_oobe_desc),
                                    trailingIcon = Icons.Rounded.ChevronRight,
                                    onClick = { onInvokeDirectItem(entry.item) }
                                )
                            }

                            else -> Unit
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsDirectoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    trailingIcon: ImageVector = Icons.Rounded.ChevronRight,
    onClick: () -> Unit
) {
    val isMaterial1 = app.acloudroid.qwq.ui.theme.LocalUiStyle.current == app.acloudroid.qwq.ui.theme.UiStyle.MATERIAL1
    val bgColor = if (selected) {
        if (isMaterial1) MaterialTheme.colorScheme.surfaceContainerHigh
        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    } else {
        Color.Transparent
    }
    val shape = if (isMaterial1) RoundedCornerShape(2.dp) else RoundedCornerShape(14.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (isMaterial1) 0.dp else 8.dp, vertical = if (isMaterial1) 0.dp else 2.dp)
            .clip(shape)
            .background(bgColor)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else 0.42f)
            .padding(horizontal = if (isMaterial1) 16.dp else 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Icon(
            imageVector = trailingIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Live search results list rendered when the search query is non-blank.
 */
@Composable
internal fun SettingsSearchResults(
    results: List<SettingsSearchCandidate>,
    onSelectResult: (SettingsSearchCandidate) -> Unit,
    modifier: Modifier = Modifier
) {
    if (results.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(36.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.settings_search_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        results.forEach { hit ->
            val icon = hit.targetSubmenu?.let { iconForSubmenu(it) } ?: iconForDirectItem(hit.item)
            val detailSubtitle = if (hit.subtitle.isNotBlank()) {
                "${hit.categoryLabel} · ${hit.subtitle}"
            } else {
                hit.categoryLabel
            }
            SettingsDirectoryRow(
                icon = icon,
                title = hit.title,
                subtitle = detailSubtitle,
                trailingIcon = if (hit.targetSubmenu != null) {
                    Icons.Rounded.ChevronRight
                } else {
                    Icons.AutoMirrored.Filled.OpenInNew
                },
                onClick = { onSelectResult(hit) }
            )
        }
    }
}

/**
 * Centered empty placeholder shown on the right detail pane in dual-pane mode before the user
 * picks a category on the left.
 */
@Composable
internal fun SettingsDetailEmptyPlaceholder(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(32.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(48.dp)
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.settings_detail_empty_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
