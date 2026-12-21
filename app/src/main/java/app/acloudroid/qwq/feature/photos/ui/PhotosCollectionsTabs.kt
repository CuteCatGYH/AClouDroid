package app.acloudroid.qwq.feature.photos.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GifBox
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.PanoramaHorizontal
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Portrait
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.R
import app.acloudroid.qwq.di.rememberAppContainer
import app.acloudroid.qwq.feature.photos.ai.work.AiIndexingProgress
import app.acloudroid.qwq.feature.photos.data.PhotoCollectionsRepo
import app.acloudroid.qwq.feature.photos.data.SmartAlbumType
import app.acloudroid.qwq.feature.photos.data.db.AlbumWithStats
import app.acloudroid.qwq.feature.photos.data.db.AiIndexStatsRow
import app.acloudroid.qwq.feature.photos.data.db.MemoryWithCover
import app.acloudroid.qwq.feature.photos.data.db.PersonWithStats
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageModel
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupDivider
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppPopupMenu
import app.acloudroid.qwq.ui.design.AppPopupMenuItem
import app.acloudroid.qwq.ui.design.AppSectionHeader
import app.acloudroid.qwq.ui.design.AppSegmentedTabs
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest

@Composable
internal fun PhotosAlbumsTabContent(
    albumsWithStats: List<AlbumWithStats>,
    currentFolderId: String,
    smartCounts: Map<SmartAlbumType, Int>,
    geoPhotoCount: Int = 0,
    recentlyDeletedCount: Int? = null,
    isSyncing: Boolean,
    imageLoader: ImageLoader,
    topPadding: Dp,
    bottomPadding: Dp,
    listState: LazyListState = rememberLazyListState(),
    smartListState: LazyListState = rememberLazyListState(),
    scrollModifier: Modifier = Modifier,
    onOpenSmartAlbum: (SmartAlbumType) -> Unit,
    onOpenPhotoMap: () -> Unit = {},
    onOpenRecentlyDeleted: () -> Unit = {},
    onOpenAlbum: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onNavigateUpFolder: () -> Unit,
    onRequestCreateAlbum: () -> Unit,
    onRenameAlbum: (String, String) -> Unit,
    onDeleteAlbum: (String) -> Unit
) {
    val realAlbums = remember(albumsWithStats) {
        albumsWithStats.filter { !it.album.id.startsWith(PhotoCollectionsRepo.SMART_ALBUM_PREFIX) }
    }
    val currentFolder = remember(realAlbums, currentFolderId) {
        if (currentFolderId.isEmpty()) null else realAlbums.firstOrNull { it.album.id == currentFolderId }
    }
    val visibleItems = remember(realAlbums, currentFolderId) {
        realAlbums.filter { it.album.parentId == currentFolderId }
    }

    var renameTarget by remember { mutableStateOf<AlbumWithStats?>(null) }
    var deleteTarget by remember { mutableStateOf<AlbumWithStats?>(null) }

    val smartTiles = remember(smartCounts, geoPhotoCount, recentlyDeletedCount) {
        buildList {
            add(SmartTileSpec(SmartAlbumType.FAVORITE, R.string.photos_smart_favorite, Icons.Default.Favorite, Color(0xFFFF4D6A), smartCounts[SmartAlbumType.FAVORITE]))
            add(SmartTileSpec(null, R.string.photos_map_title, Icons.Default.Map, Color(0xFF0EA5E9), geoPhotoCount, isPhotoMap = true))
            add(SmartTileSpec(SmartAlbumType.VIDEO, R.string.photos_smart_video, Icons.Default.Videocam, Color(0xFF3B82F6), smartCounts[SmartAlbumType.VIDEO]))
            add(SmartTileSpec(SmartAlbumType.LIVE, R.string.photos_smart_live, Icons.Default.MotionPhotosOn, Color(0xFFF59E0B), smartCounts[SmartAlbumType.LIVE]))
            add(SmartTileSpec(SmartAlbumType.DEPTH, R.string.photos_smart_portrait, Icons.Default.Portrait, Color(0xFF14B8A6), smartCounts[SmartAlbumType.DEPTH]))
            add(SmartTileSpec(SmartAlbumType.SCREENSHOT, R.string.photos_smart_screenshot, Icons.Default.Screenshot, Color(0xFF10B981), smartCounts[SmartAlbumType.SCREENSHOT]))
            if ((smartCounts[SmartAlbumType.SELFIE] ?: 0) > 0) {
                add(SmartTileSpec(SmartAlbumType.SELFIE, R.string.photos_smart_selfie, Icons.Default.Face, Color(0xFF8B5CF6), smartCounts[SmartAlbumType.SELFIE]))
            }
            add(SmartTileSpec(SmartAlbumType.PANORAMA, R.string.photos_smart_panorama, Icons.Default.PanoramaHorizontal, Color(0xFF06B6D4), smartCounts[SmartAlbumType.PANORAMA]))
            add(SmartTileSpec(SmartAlbumType.SLOMO, R.string.photos_smart_slomo, Icons.Default.SlowMotionVideo, Color(0xFFEC4899), smartCounts[SmartAlbumType.SLOMO]))
            add(SmartTileSpec(SmartAlbumType.TIMELAPSE, R.string.photos_smart_timelapse, Icons.Default.Timelapse, Color(0xFF6366F1), smartCounts[SmartAlbumType.TIMELAPSE]))
            if ((smartCounts[SmartAlbumType.ANIMATED] ?: 0) > 0) {
                add(SmartTileSpec(SmartAlbumType.ANIMATED, R.string.photos_smart_animated, Icons.Default.GifBox, Color(0xFFF97316), smartCounts[SmartAlbumType.ANIMATED]))
            }
            add(SmartTileSpec(SmartAlbumType.HIDDEN, R.string.photos_smart_hidden, Icons.Default.VisibilityOff, Color(0xFF64748B), smartCounts[SmartAlbumType.HIDDEN]))
            add(SmartTileSpec(null, R.string.photos_recently_deleted_title, Icons.Default.Delete, Color(0xFFEF4444), recentlyDeletedCount, isRecentlyDeleted = true))
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val availWidthDp = maxWidth
        val isExpandedTwoPane = availWidthDp >= 800.dp && currentFolderId.isEmpty()
        val isMediumWidth = availWidthDp >= 560.dp

        if (isExpandedTwoPane) {
            val rightPaneWidth = (availWidthDp.value - 364f).coerceAtLeast(320f)
            val rightCols = (rightPaneWidth / 185f).toInt().coerceIn(2, 5)
            val visibleChunks = remember(visibleItems, rightCols) { visibleItems.chunked(rightCols) }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                LazyColumn(
                    state = smartListState,
                    modifier = Modifier
                        .width(300.dp)
                        .fillMaxHeight()
                        .then(scrollModifier),
                    contentPadding = PaddingValues(
                        top = topPadding + 10.dp,
                        bottom = bottomPadding + 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "smart_header") {
                        AppSectionHeader(title = stringResource(R.string.photos_smart_section))
                    }
                    item(key = "smart_card") {
                        SmartAlbumRowsCard(
                            specs = smartTiles,
                            onOpenSmartAlbum = onOpenSmartAlbum,
                            onOpenPhotoMap = onOpenPhotoMap,
                            onOpenRecentlyDeleted = onOpenRecentlyDeleted
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(scrollModifier),
                    contentPadding = PaddingValues(
                        top = topPadding + 10.dp,
                        bottom = bottomPadding + 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    myAlbumsGridSection(
                        columns = rightCols,
                        visibleItems = visibleItems,
                        visibleChunks = visibleChunks,
                        realAlbums = realAlbums,
                        isSyncing = isSyncing,
                        imageLoader = imageLoader,
                        onRequestCreateAlbum = onRequestCreateAlbum,
                        onOpenAlbum = onOpenAlbum,
                        onOpenFolder = onOpenFolder,
                        onRenameTarget = { renameTarget = it },
                        onDeleteTarget = { deleteTarget = it }
                    )
                }
            }
        } else {
            val hPad = if (isMediumWidth) 20.dp else 16.dp
            val cols = ((availWidthDp.value - hPad.value * 2f) / 175f).toInt().coerceIn(2, 6)
            val visibleChunks = remember(visibleItems, cols) { visibleItems.chunked(cols) }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().then(scrollModifier),
                contentPadding = PaddingValues(
                    start = hPad,
                    end = hPad,
                    top = topPadding + 8.dp,
                    bottom = bottomPadding + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (currentFolderId.isEmpty()) {
                    item(key = "smart_header") {
                        AppSectionHeader(title = stringResource(R.string.photos_smart_section))
                    }
                    item(key = "smart_card") {
                        if (isMediumWidth) {
                            val half = (smartTiles.size + 1) / 2
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                SmartAlbumRowsCard(
                                    specs = smartTiles.subList(0, half),
                                    onOpenSmartAlbum = onOpenSmartAlbum,
                                    onOpenPhotoMap = onOpenPhotoMap,
                                    onOpenRecentlyDeleted = onOpenRecentlyDeleted,
                                    modifier = Modifier.weight(1f)
                                )
                                SmartAlbumRowsCard(
                                    specs = smartTiles.subList(half, smartTiles.size),
                                    onOpenSmartAlbum = onOpenSmartAlbum,
                                    onOpenPhotoMap = onOpenPhotoMap,
                                    onOpenRecentlyDeleted = onOpenRecentlyDeleted,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else {
                            SmartAlbumRowsCard(
                                specs = smartTiles,
                                onOpenSmartAlbum = onOpenSmartAlbum,
                                onOpenPhotoMap = onOpenPhotoMap,
                                onOpenRecentlyDeleted = onOpenRecentlyDeleted
                            )
                        }
                    }
                } else {
                    item(key = "folder_breadcrumb") {
                        FolderBreadcrumbCard(
                            title = currentFolder?.album?.name ?: stringResource(R.string.photos_folder_badge),
                            onNavigateUpFolder = onNavigateUpFolder,
                            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()
                        )
                    }
                }

                myAlbumsGridSection(
                    columns = cols,
                    visibleItems = visibleItems,
                    visibleChunks = visibleChunks,
                    realAlbums = realAlbums,
                    isSyncing = isSyncing,
                    imageLoader = imageLoader,
                    onRequestCreateAlbum = onRequestCreateAlbum,
                    onOpenAlbum = onOpenAlbum,
                    onOpenFolder = onOpenFolder,
                    onRenameTarget = { renameTarget = it },
                    onDeleteTarget = { deleteTarget = it }
                )
            }
        }
    }

    renameTarget?.let { target ->
        var text by remember(target.album.id) { mutableStateOf(target.album.name) }
        AppAlertDialog(
            onDismissRequest = { renameTarget = null },
            title = stringResource(R.string.photos_dialog_rename_title),
            confirmText = stringResource(R.string.photos_action_confirm),
            dismissText = stringResource(R.string.photos_action_cancel),
            confirmEnabled = text.trim().isNotEmpty(),
            onConfirm = {
                onRenameAlbum(target.album.id, text.trim())
                renameTarget = null
            }
        ) {
            AppTextField(
                value = text,
                onValueChange = { text = it },
                label = stringResource(R.string.photos_dialog_name_hint),
                singleLine = true
            )
        }
    }

    deleteTarget?.let { target ->
        AppAlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = stringResource(R.string.photos_dialog_delete_title, target.album.name),
            summary = stringResource(R.string.photos_dialog_delete_message, target.album.name),
            confirmText = stringResource(R.string.photos_action_delete),
            dismissText = stringResource(R.string.photos_action_cancel),
            isDestructive = true,
            onConfirm = {
                onDeleteAlbum(target.album.id)
                deleteTarget = null
            }
        )
    }
}

private data class SmartTileSpec(
    val type: SmartAlbumType?,
    val labelRes: Int,
    val icon: ImageVector,
    val tint: Color,
    val count: Int?,
    val isPhotoMap: Boolean = false,
    val isRecentlyDeleted: Boolean = false
)

@Composable
private fun AlbumGridCard(
    item: AlbumWithStats,
    displayCount: Int,
    imageLoader: ImageLoader,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val context = LocalContext.current
    val appSettings = rememberAppContainer().appSettings
    val unnamedCollapsed by appSettings.photosUnnamedPeopleCollapsed.collectAsStateWithLifecycle()
    val isFolder = item.album.albumType == 3
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            val coverMaster = item.resolvedCoverMasterId
            if (!isFolder && !coverMaster.isNullOrBlank()) {
                val model = remember(
                    coverMaster,
                    item.resolvedCoverThumbUrl,
                    item.resolvedCoverUrlFetchedAt,
                    item.resolvedCoverSessionGen
                ) {
                    ICloudImageModel(
                        recordName = coverMaster,
                        masterId = coverMaster,
                        url = item.resolvedCoverThumbUrl,
                        fetchedAt = item.resolvedCoverUrlFetchedAt,
                        sessionGeneration = item.resolvedCoverSessionGen,
                        quality = ICloudImageModel.Quality.THUMB
                    )
                }
                AsyncImage(
                    model = ImageRequest.Builder(context).data(model).crossfade(true).build(),
                    imageLoader = imageLoader,
                    contentDescription = item.album.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = if (isFolder) Icons.Default.Folder else Icons.Default.Collections,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(44.dp)
                )
            }

            if (isFolder) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.photos_folder_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.36f),
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable { menuExpanded = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                AppPopupMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    items = listOf(
                        AppPopupMenuItem(
                            label = stringResource(R.string.photos_action_rename),
                            icon = AppIcons.edit(),
                            onClick = {
                                menuExpanded = false
                                onRenameClick()
                            }
                        ),
                        AppPopupMenuItem(
                            label = stringResource(R.string.photos_action_delete),
                            icon = AppIcons.delete(),
                            onClick = {
                                menuExpanded = false
                                onDeleteClick()
                            }
                        )
                    )
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.album.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.photos_album_count, displayCount),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
internal fun CreateAlbumDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, isFolder: Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(0) } // 0 = album, 1 = folder
    val types = listOf(
        stringResource(R.string.photos_dialog_type_album),
        stringResource(R.string.photos_dialog_type_folder)
    )
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.photos_dialog_create_title),
        confirmText = stringResource(R.string.photos_action_confirm),
        dismissText = stringResource(R.string.photos_action_cancel),
        confirmEnabled = name.trim().isNotEmpty(),
        onConfirm = { onCreate(name.trim(), selectedType == 1) }
    ) {
        AppSegmentedTabs(
            tabs = types,
            selectedIndex = selectedType,
            onSelect = { selectedType = it },
            compact = true
        )
        Spacer(Modifier.height(12.dp))
        AppTextField(
            value = name,
            onValueChange = { name = it },
            label = stringResource(R.string.photos_dialog_name_hint),
            singleLine = true
        )
    }
}

@Composable
private fun SmartAlbumRowsCard(
    specs: List<SmartTileSpec>,
    onOpenSmartAlbum: (SmartAlbumType) -> Unit,
    onOpenPhotoMap: () -> Unit = {},
    onOpenRecentlyDeleted: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    AppGroupedCard(modifier = modifier) {
        specs.forEachIndexed { idx, spec ->
            if (idx > 0) AppGroupDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        when {
                            spec.isPhotoMap -> onOpenPhotoMap()
                            spec.isRecentlyDeleted -> onOpenRecentlyDeleted()
                            else -> spec.type?.let(onOpenSmartAlbum)
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(spec.tint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        tint = spec.tint,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    text = stringResource(spec.labelRes),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (spec.count != null) {
                    Text(
                        text = spec.count.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Icon(
                    imageVector = AppIcons.chevronRight(),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun FolderBreadcrumbCard(
    title: String,
    onNavigateUpFolder: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppGroupedCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onNavigateUpFolder)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.photos_back_cd),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private fun LazyListScope.myAlbumsGridSection(
    columns: Int,
    visibleItems: List<AlbumWithStats>,
    visibleChunks: List<List<AlbumWithStats>>,
    realAlbums: List<AlbumWithStats>,
    isSyncing: Boolean,
    imageLoader: ImageLoader,
    onRequestCreateAlbum: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onRenameTarget: (AlbumWithStats) -> Unit,
    onDeleteTarget: (AlbumWithStats) -> Unit
) {
    item(key = "my_albums_header") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            AppSectionHeader(
                title = stringResource(R.string.photos_my_albums_section),
                modifier = Modifier.weight(1f)
            )
            AppIconButton(
                onClick = onRequestCreateAlbum,
                tooltip = stringResource(R.string.photos_action_new_album)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.photos_action_new_album),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    if (visibleItems.isEmpty()) {
        item(key = "albums_empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 36.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isSyncing) {
                    AppCircularProgressIndicator(size = 28.dp)
                } else {
                    Text(
                        text = stringResource(R.string.photos_albums_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    } else {
        items(
            items = visibleChunks,
            key = { row -> row.joinToString("_") { it.album.id } }
        ) { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                for (item in row) {
                    val childCount = remember(realAlbums, item.album.id) {
                        if (item.album.albumType == 3) {
                            realAlbums.count { it.album.parentId == item.album.id }
                        } else {
                            item.itemCount
                        }
                    }
                    AlbumGridCard(
                        item = item,
                        displayCount = childCount,
                        imageLoader = imageLoader,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (item.album.albumType == 3) {
                                onOpenFolder(item.album.id)
                            } else {
                                onOpenAlbum(item.album.id)
                            }
                        },
                        onRenameClick = { onRenameTarget(item) },
                        onDeleteClick = { onDeleteTarget(item) }
                    )
                }
                repeat(columns - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun PhotosPeopleTabContent(
    people: List<PersonWithStats>,
    unnamedPeople: List<PersonWithStats> = emptyList(),
    edgeAiEnabled: Boolean = false,
    aiStats: AiIndexStatsRow = AiIndexStatsRow(0, 0, 0, 0),
    aiProgress: AiIndexingProgress = AiIndexingProgress(),
    isSyncing: Boolean,
    imageLoader: ImageLoader,
    topPadding: Dp,
    bottomPadding: Dp,
    listState: LazyListState = rememberLazyListState(),
    scrollModifier: Modifier = Modifier,
    onOpenAiSetup: () -> Unit = {},
    onOpenEdgeAiSettings: () -> Unit = onOpenAiSetup,
    onOpenPerson: (String) -> Unit
) {
    val context = LocalContext.current
    val appSettings = rememberAppContainer().appSettings
    val unnamedCollapsed by appSettings.photosUnnamedPeopleCollapsed.collectAsStateWithLifecycle()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val hPad = if (maxWidth >= 600.dp) 24.dp else 16.dp
        val columns = ((maxWidth.value - hPad.value * 2f) / 160f).toInt().coerceIn(2, 6)
        val chunks = remember(people, columns) { people.chunked(columns) }
        val unnamedChunks = remember(unnamedPeople, columns) { unnamedPeople.chunked(columns) }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(scrollModifier),
            contentPadding = PaddingValues(
                start = hPad,
                end = hPad,
                top = topPadding + 10.dp,
                bottom = bottomPadding + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            val allAnalyzed = edgeAiEnabled && aiStats.visibleTotal > 0 && aiStats.facePetCount >= aiStats.visibleTotal
            if (!allAnalyzed) {
                item(key = "people_e2ee_notice") {
                    val doneCount = maxOf(aiStats.facePetCount, aiProgress.cumulativeDone)
                    val totalCount = maxOf(aiStats.visibleTotal, aiProgress.cumulativeTotal)
                    val statusText = when {
                        !edgeAiEnabled -> stringResource(R.string.photos_people_e2ee_notice)
                        aiProgress.pausedThermal -> stringResource(
                            R.string.settings_item_edge_ai_index_paused_thermal,
                            doneCount,
                            totalCount
                        )
                        aiProgress.isRunning -> aiProgress.formatRunningText(context)
                        else -> stringResource(
                            R.string.photos_people_ai_progress,
                            aiStats.facePetCount,
                            aiStats.visibleTotal
                        )
                    }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        AppGroupedCard(
                            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                            onClick = if (edgeAiEnabled) onOpenAiSetup else null
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = if (edgeAiEnabled && aiProgress.pausedThermal) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (!edgeAiEnabled) {
                                    Spacer(Modifier.height(6.dp))
                                    AppTextActionButton(
                                        text = stringResource(R.string.photos_people_enable_ai_cta),
                                        onClick = onOpenEdgeAiSettings
                                    )
                                }
                            }
                        }
                    }
                }
            }

        if (people.isEmpty() && unnamedPeople.isEmpty()) {
            item(key = "people_empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSyncing) {
                        AppCircularProgressIndicator(size = 28.dp)
                    } else {
                        Text(
                            text = stringResource(R.string.photos_people_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            if (people.isNotEmpty()) {
                items(
                    items = chunks,
                    key = { row -> "named_" + row.joinToString("_") { it.person.id } }
                ) { row ->
                    PeopleGridRow(
                        row = row,
                        columns = columns,
                        context = context,
                        imageLoader = imageLoader,
                        fallbackPrefixRes = R.string.photos_people_unnamed_name,
                        fallbackStartIndex = 1,
                        onOpenPerson = onOpenPerson
                    )
                }
            }

            if (unnamedPeople.isNotEmpty()) {
                item(key = "unnamed_people_header") {
                    val arrowRotation by animateFloatAsState(
                        targetValue = if (unnamedCollapsed) 0f else 180f,
                        label = "unnamed_people_expand_arrow"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { appSettings.setPhotosUnnamedPeopleCollapsed(!unnamedCollapsed) }
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.photos_people_unnamed_section, unnamedPeople.size),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = stringResource(
                                if (unnamedCollapsed) R.string.photos_people_unnamed_expand
                                else R.string.photos_people_unnamed_collapse
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(20.dp)
                                .rotate(arrowRotation)
                        )
                    }
                }
                if (!unnamedCollapsed) {
                    items(
                        items = unnamedChunks,
                        key = { row -> "unnamed_" + row.joinToString("_") { it.person.id } }
                    ) { row ->
                        val chunkIdx = unnamedChunks.indexOf(row)
                        PeopleGridRow(
                            row = row,
                            columns = columns,
                            context = context,
                            imageLoader = imageLoader,
                            fallbackPrefixRes = R.string.photos_people_unnamed_name,
                            fallbackStartIndex = chunkIdx * columns + 1,
                            onOpenPerson = onOpenPerson
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun PeopleGridRow(
    row: List<PersonWithStats>,
    columns: Int,
    context: android.content.Context,
    imageLoader: ImageLoader,
    fallbackPrefixRes: Int,
    fallbackStartIndex: Int,
    onOpenPerson: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        row.forEachIndexed { idxInRow, entry ->
            val p = entry.person
            val isPet = p.detectionType >= 2
            val rawName = p.displayName.ifBlank { p.fullName }
            val name = rawName.ifBlank {
                if (isPet) {
                    stringResource(R.string.photos_people_unnamed_pet_name, fallbackStartIndex + idxInRow)
                } else {
                    stringResource(fallbackPrefixRes, fallbackStartIndex + idxInRow)
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onOpenPerson(p.id) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(96.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = rawName.take(1).ifBlank { if (isPet) "🐾" else "?" },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    val localAvatar = p.localAvatarPath?.takeIf { it.isNotBlank() && java.io.File(it).exists() }
                    val cropUrl = p.faceCropUrl
                    val cropId = p.faceCropId
                    if (localAvatar != null) {
                        val req = remember(localAvatar) {
                            ImageRequest.Builder(context)
                                .data(java.io.File(localAvatar))
                                .crossfade(true)
                                .build()
                        }
                        AsyncImage(
                            model = req,
                            imageLoader = imageLoader,
                            contentDescription = name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (!cropUrl.isNullOrBlank() && !cropId.isNullOrBlank()) {
                        val req = remember(cropId, cropUrl) {
                            ImageRequest.Builder(context)
                                .data(cropUrl)
                                .memoryCacheKey("facecrop_$cropId")
                                .diskCacheKey("facecrop_$cropId")
                                .crossfade(true)
                                .build()
                        }
                        AsyncImage(
                            model = req,
                            imageLoader = imageLoader,
                            contentDescription = name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (isPet) {
                        Icon(
                            imageVector = Icons.Default.Pets,
                            contentDescription = stringResource(R.string.photos_person_pet_badge),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
                Text(
                    text = stringResource(R.string.photos_album_count, entry.photoCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        repeat(columns - row.size) {
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
internal fun PhotosMemoriesTabContent(
    memories: List<MemoryWithCover>,
    isSyncing: Boolean,
    imageLoader: ImageLoader,
    topPadding: Dp,
    bottomPadding: Dp,
    listState: LazyListState = rememberLazyListState(),
    scrollModifier: Modifier = Modifier,
    onOpenMemory: (String) -> Unit,
    onPlayMemoryMovie: (String) -> Unit
) {
    val context = LocalContext.current
    val appSettings = rememberAppContainer().appSettings
    val unnamedCollapsed by appSettings.photosUnnamedPeopleCollapsed.collectAsStateWithLifecycle()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val hPad = if (maxWidth >= 600.dp) 20.dp else 16.dp
        val columns = when {
            maxWidth >= 900.dp -> 3
            maxWidth >= 560.dp -> 2
            else -> 1
        }
        val chunks = remember(memories, columns) { memories.chunked(columns) }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(scrollModifier),
            contentPadding = PaddingValues(
                start = hPad,
                end = hPad,
                top = topPadding + 10.dp,
                bottom = bottomPadding + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (memories.isEmpty()) {
                item(key = "memories_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 56.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSyncing) {
                            AppCircularProgressIndicator(size = 28.dp)
                        } else {
                            Text(
                                text = stringResource(R.string.photos_memories_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = chunks,
                    key = { row -> row.joinToString("_") { it.memory.id } }
                ) { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        for (entry in row) {
                            MemoryHeroCard(
                                entry = entry,
                                context = context,
                                imageLoader = imageLoader,
                                modifier = Modifier.weight(1f),
                                onOpenMemory = { onOpenMemory(entry.memory.id) },
                                onPlayMemoryMovie = {
                                    val targetWebId = entry.memory.remappedId?.takeIf { it.isNotBlank() }
                                        ?: entry.memory.id
                                    onPlayMemoryMovie(targetWebId)
                                }
                            )
                        }
                        repeat(columns - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryHeroCard(
    entry: MemoryWithCover,
    context: android.content.Context,
    imageLoader: ImageLoader,
    modifier: Modifier = Modifier,
    onOpenMemory: () -> Unit,
    onPlayMemoryMovie: () -> Unit
) {
    val mem = entry.memory
    val coverMaster = entry.resolvedCoverMasterId
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1.45f)
            .clip(RoundedCornerShape(22.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onOpenMemory)
    ) {
        if (!coverMaster.isNullOrBlank()) {
            val model = remember(
                mem.keyAssetId,
                coverMaster,
                entry.resolvedCoverThumbUrl,
                entry.resolvedCoverUrlFetchedAt,
                entry.resolvedCoverSessionGen
            ) {
                ICloudImageModel(
                    recordName = mem.keyAssetId ?: coverMaster,
                    masterId = coverMaster,
                    url = entry.resolvedCoverThumbUrl,
                    fetchedAt = entry.resolvedCoverUrlFetchedAt,
                    sessionGeneration = entry.resolvedCoverSessionGen,
                    quality = ICloudImageModel.Quality.MEDIUM
                )
            }
            AsyncImage(
                model = ImageRequest.Builder(context).data(model).crossfade(true).build(),
                imageLoader = imageLoader,
                contentDescription = mem.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.PhotoLibrary,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier
                    .size(48.dp)
                    .align(Alignment.Center)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.12f),
                            Color.Black.copy(alpha = 0.78f)
                        )
                    )
                )
        )

        if (mem.isFavorite) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = null,
                tint = Color(0xFFFF4D6A),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
                    .size(22.dp)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                val displayTitle = remember(mem.title, mem.subtitle) {
                    (mem.title.ifBlank { mem.subtitle }).replace("\n", "")
                }
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (mem.subtitle.isNotBlank() && mem.title.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = mem.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.photos_album_count, mem.assetCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.8f)
                )
            }

            Spacer(Modifier.width(12.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = Color.White.copy(alpha = 0.22f),
                modifier = Modifier.clickable(onClick = onPlayMemoryMovie)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.photos_memory_play_web),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }
        }
    }
}
