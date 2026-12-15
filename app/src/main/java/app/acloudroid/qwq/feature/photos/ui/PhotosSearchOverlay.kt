package app.acloudroid.qwq.feature.photos.ui

import android.content.Context
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GifBox
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.PanoramaHorizontal
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Portrait
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.feature.photos.ai.work.SearchMatchOrigin
import app.acloudroid.qwq.feature.photos.data.PhotoSearchMediaTypeFilter
import app.acloudroid.qwq.feature.photos.data.SmartAlbumType
import app.acloudroid.qwq.feature.photos.data.db.AlbumWithStats
import app.acloudroid.qwq.feature.photos.data.db.MemoryWithCover
import app.acloudroid.qwq.feature.photos.data.db.PersonWithStats
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageModel
import app.acloudroid.qwq.provider.PickerDateRange
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppSectionHeader
import app.acloudroid.qwq.ui.design.AppSegmentedTabs
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.theme.LocalMaterial1Colors
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotosSearchOverlay(
    query: String,
    mediaFilter: PhotoSearchMediaTypeFilter,
    suggestions: PhotosSearchSuggestions,
    smartCounts: Map<SmartAlbumType, Int>,
    results: List<PhotoAssetEntity>,
    searchMatchOrigins: Map<String, SearchMatchOrigin> = emptyMap(),
    isAiWarming: Boolean = false,
    recentQueries: List<String>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    isChildOverlayOpen: Boolean,
    imageLoader: ImageLoader,
    thumbnailBounds: ThumbnailBoundsTracker,
    rootCoords: LayoutCoordinates?,
    contentPadding: PaddingValues,
    onQueryChange: (String) -> Unit,
    onSubmitQuery: (String) -> Unit,
    onFilterChange: (PhotoSearchMediaTypeFilter) -> Unit,
    onClearRecentQueries: () -> Unit,
    onLoadMore: () -> Unit,
    onClose: () -> Unit,
    onOpenPhoto: (PhotoAssetEntity, List<PhotoAssetEntity>) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenMemory: (String) -> Unit,
    onPlayMemoryWeb: (String) -> Unit
) {
    val style = LocalUiStyle.current
    val surfaceBg = if (style == UiStyle.MIUIX) {
        MiuixTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.background
    }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // Enter / predictive-back / commit-exit animation states (aligned with SettingsContainer)
    val enterProgress = remember { Animatable(0f) }
    var isClosing by remember { mutableStateOf(false) }
    var closingFromGesture by remember { mutableStateOf(false) }
    var closeCommitStartProgress by remember { mutableStateOf(0f) }
    val exitProgress = remember { Animatable(0f) }
    var closeGestureProgress by remember { mutableStateOf<Float?>(null) }
    var closeGestureEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var clearQueryGestureProgress by remember { mutableStateOf<Float?>(null) }
    var clearQueryGestureEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var animJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 460f
            )
        )
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    fun closeWithAnimation(fromGestureProgress: Float? = null) {
        if (isClosing) return
        keyboardController?.hide()
        focusManager.clearFocus()
        isClosing = true
        closingFromGesture = fromGestureProgress != null && fromGestureProgress > 0.001f
        closeCommitStartProgress = (fromGestureProgress ?: 0f).coerceIn(0f, 1f)
        closeGestureProgress = null
        animJob?.cancel()
        animJob = scope.launch {
            exitProgress.snapTo(0f)
            exitProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (closingFromGesture) 170 else 155,
                    easing = FastOutLinearInEasing
                )
            )
            onClose()
        }
    }

    val nearEnd by remember(listState, hasMore, isLoadingMore) {
        derivedStateOf {
            if (!hasMore || isLoadingMore) return@derivedStateOf false
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= total - 3
        }
    }
    LaunchedEffect(nearEnd) {
        if (nearEnd) onLoadMore()
    }

    PredictiveBackHandler(enabled = !isChildOverlayOpen && !isClosing) { flow ->
        val clearingQuery = query.isNotEmpty()
        var lastProgress = 0f
        try {
            flow.collect { backEvent ->
                lastProgress = backEvent.progress.coerceIn(0f, 1f)
                if (clearingQuery) {
                    clearQueryGestureEdge = backEvent.swipeEdge
                    clearQueryGestureProgress = lastProgress
                } else {
                    closeGestureEdge = backEvent.swipeEdge
                    closeGestureProgress = lastProgress
                }
            }
            if (clearingQuery) {
                clearQueryGestureProgress = null
                onQueryChange("")
            } else {
                closeWithAnimation(lastProgress)
            }
        } catch (e: CancellationException) {
            if (clearingQuery) {
                val from = clearQueryGestureProgress ?: lastProgress
                animJob?.cancel()
                animJob = scope.launch {
                    val restore = Animatable(from)
                    restore.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = 480f
                        )
                    ) { clearQueryGestureProgress = value }
                    clearQueryGestureProgress = null
                }
            } else {
                val from = closeGestureProgress ?: lastProgress
                animJob?.cancel()
                animJob = scope.launch {
                    val restore = Animatable(from)
                    restore.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = 480f
                        )
                    ) { closeGestureProgress = value }
                    closeGestureProgress = null
                }
            }
            throw e
        }
    }

    val enterSlidePx = with(density) { 24.dp.toPx() }
    val exitSlidePx = with(density) { 72.dp.toPx() }
    val gestureShiftPx = with(density) { 28.dp.toPx() }
    val clearShiftPx = with(density) { 36.dp.toPx() }
    val maxCornerPx = with(density) { 28.dp.toPx() }
    val enterCornerPx = with(density) { 20.dp.toPx() }
    val maxShadowPx = with(density) { 18.dp.toPx() }

    val openT = enterProgress.value.coerceIn(0f, 1f)
    val gestureP = closeGestureProgress?.coerceIn(0f, 1f)
    val exitT = exitProgress.value.coerceIn(0f, 1f)
    val edgeSign = if (closeGestureEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
    val clearP = clearQueryGestureProgress?.coerceIn(0f, 1f) ?: 0f
    val clearEdgeSign = if (clearQueryGestureEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f

    val scrimAlpha = when {
        isClosing -> {
            val base = if (closingFromGesture) 1f - closeCommitStartProgress else 1f
            0.22f * base * (1f - exitT)
        }
        gestureP != null -> 0.22f * (1f - gestureP)
        else -> 0.22f * openT
    }.coerceIn(0f, 0.22f)

    Box(modifier = Modifier.fillMaxSize()) {
        if (scrimAlpha > 0.002f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
            )
        }

        Surface(
            color = surfaceBg,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    transformOrigin = TransformOrigin.Center
                    when {
                        isClosing && closingFromGesture -> {
                            val startScale = lerp(1f, 0.88f, closeCommitStartProgress)
                            val startTx = edgeSign * closeCommitStartProgress * gestureShiftPx
                            val startCorner = lerp(0f, maxCornerPx, closeCommitStartProgress)
                            val s = lerp(startScale, 0.83f, exitT)
                            scaleX = s
                            scaleY = s
                            translationX = startTx + edgeSign * exitSlidePx * exitT
                            alpha = (1f - exitT).coerceIn(0f, 1f)
                            val corner = startCorner.coerceAtLeast(enterCornerPx)
                            clip = true
                            shape = RoundedCornerShape(corner)
                            shadowElevation = maxShadowPx * (1f - exitT)
                        }

                        isClosing -> {
                            val s = lerp(1f, 0.95f, exitT)
                            scaleX = s
                            scaleY = s
                            translationX = exitSlidePx * exitT
                            alpha = (1f - exitT).coerceIn(0f, 1f)
                            val corner = enterCornerPx * exitT
                            clip = corner > 0.5f
                            if (clip) shape = RoundedCornerShape(corner)
                            shadowElevation = maxShadowPx * 0.5f * (1f - exitT)
                        }

                        gestureP != null -> {
                            val s = lerp(1f, 0.88f, gestureP)
                            scaleX = s
                            scaleY = s
                            translationX = edgeSign * gestureP * gestureShiftPx
                            alpha = 1f
                            val corner = lerp(0f, maxCornerPx, gestureP)
                            clip = corner > 0.5f
                            if (clip) shape = RoundedCornerShape(corner)
                            shadowElevation = maxShadowPx * gestureP
                        }

                        openT < 0.999f -> {
                            val s = lerp(0.96f, 1f, openT)
                            scaleX = s
                            scaleY = s
                            translationY = (1f - openT) * enterSlidePx
                            alpha = (openT * 1.45f).coerceIn(0f, 1f)
                            val corner = (1f - openT) * enterCornerPx
                            clip = corner > 0.5f
                            if (clip) shape = RoundedCornerShape(corner)
                            shadowElevation = maxShadowPx * 0.45f * (1f - openT)
                        }

                        else -> {
                            scaleX = 1f
                            scaleY = 1f
                            translationX = 0f
                            translationY = 0f
                            alpha = 1f
                            clip = false
                            shadowElevation = 0f
                        }
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .imePadding()
            ) {
                PhotosSearchHeader(
                    query = query,
                    mediaFilter = mediaFilter,
                    focusRequester = focusRequester,
                    onQueryChange = onQueryChange,
                    onSubmit = {
                        onSubmitQuery(query)
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    },
                    onFilterChange = onFilterChange,
                    onClose = { closeWithAnimation(null) }
                )

                if (isAiWarming) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppCircularProgressIndicator(size = 12.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.photos_search_ai_warming),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .graphicsLayer {
                            if (clearP > 0.001f) {
                                translationX = clearEdgeSign * clearP * clearShiftPx
                                alpha = (1f - 0.35f * clearP).coerceIn(0.6f, 1f)
                            }
                        }
                ) {
                val maxWidthDp = maxWidth
                val isWide = maxWidthDp >= 600.dp
                val hPad = if (isWide) 20.dp else 16.dp
                val adaptiveCols = (maxWidthDp.value / 145f).toInt().coerceIn(3, 8)
                val photoChunks = remember(results, adaptiveCols) { results.chunked(adaptiveCols) }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = 8.dp,
                        bottom = contentPadding.calculateBottomPadding() + 24.dp
                    )
                ) {
                    if (query.isBlank()) {
                        if (recentQueries.isNotEmpty()) {
                            item(key = "recent_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.photos_search_section_recent),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    AppTextActionButton(
                                        text = stringResource(R.string.photos_search_clear_history),
                                        onClick = onClearRecentQueries
                                    )
                                }
                            }
                            item(key = "recent_chips") {
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    for (term in recentQueries) {
                                        SearchChipPill(
                                            label = term,
                                            icon = Icons.Default.History,
                                            onClick = {
                                                onSubmitQuery(term)
                                                keyboardController?.hide()
                                                focusManager.clearFocus()
                                            }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                        }

                        if (suggestions.smartAlbums.isNotEmpty()) {
                            item(key = "smart_header") {
                                AppSectionHeader(
                                    title = stringResource(R.string.photos_search_section_categories),
                                    modifier = Modifier.padding(horizontal = hPad, vertical = 4.dp)
                                )
                            }
                            item(key = "smart_chips") {
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    for (type in suggestions.smartAlbums) {
                                        val label = stringResource(smartTitleRes(type))
                                        val count = smartCounts[type]
                                        val chipText = if (count != null) "$label ($count)" else label
                                        SearchChipPill(
                                            label = chipText,
                                            icon = smartSearchIcon(type),
                                            onClick = {
                                                onSubmitQuery(label)
                                                keyboardController?.hide()
                                                focusManager.clearFocus()
                                            }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        if (suggestions.people.isNotEmpty()) {
                            item(key = "people_header") {
                                AppSectionHeader(
                                    title = stringResource(R.string.photos_search_section_people),
                                    modifier = Modifier.padding(horizontal = hPad, vertical = 4.dp)
                                )
                            }
                            item(key = "people_row") {
                                SearchPeopleStrip(
                                    people = suggestions.people,
                                    horizontalPad = hPad,
                                    context = context,
                                    imageLoader = imageLoader,
                                    onOpenPerson = { personId ->
                                        keyboardController?.hide()
                                        onOpenPerson(personId)
                                    }
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        if (suggestions.memories.isNotEmpty()) {
                            item(key = "memories_header") {
                                AppSectionHeader(
                                    title = stringResource(R.string.photos_search_section_memories),
                                    modifier = Modifier.padding(horizontal = hPad, vertical = 4.dp)
                                )
                            }
                            item(key = "memories_row") {
                                SearchMemoriesStrip(
                                    memories = suggestions.memories,
                                    horizontalPad = hPad,
                                    context = context,
                                    imageLoader = imageLoader,
                                    onOpenMemory = { memoryId ->
                                        keyboardController?.hide()
                                        onOpenMemory(memoryId)
                                    },
                                    onPlayMemoryWeb = { memoryId ->
                                        keyboardController?.hide()
                                        onPlayMemoryWeb(memoryId)
                                    }
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        if (suggestions.albums.isNotEmpty()) {
                            item(key = "albums_header") {
                                AppSectionHeader(
                                    title = stringResource(R.string.photos_search_section_albums),
                                    modifier = Modifier.padding(horizontal = hPad, vertical = 4.dp)
                                )
                            }
                            item(key = "albums_row") {
                                SearchAlbumsStrip(
                                    albums = suggestions.albums,
                                    horizontalPad = hPad,
                                    context = context,
                                    imageLoader = imageLoader,
                                    onOpenAlbum = { albumId ->
                                        keyboardController?.hide()
                                        onOpenAlbum(albumId)
                                    }
                                )
                            }
                        }
                    } else {
                        val hasMatchedCollections = suggestions.dateRange != null ||
                            suggestions.people.isNotEmpty() ||
                            suggestions.memories.isNotEmpty() ||
                            suggestions.albums.isNotEmpty()

                        if (hasMatchedCollections) {
                            item(key = "matched_header") {
                                AppSectionHeader(
                                    title = stringResource(R.string.photos_search_section_suggestions),
                                    modifier = Modifier.padding(horizontal = hPad, vertical = 4.dp)
                                )
                            }
                            suggestions.dateRange?.let { range ->
                                item(key = "date_card") {
                                    SearchDateBannerCard(
                                        range = range,
                                        horizontalPad = hPad,
                                        onClick = {
                                            onSubmitQuery(query)
                                            keyboardController?.hide()
                                            focusManager.clearFocus()
                                        }
                                    )
                                }
                            }
                            if (suggestions.people.isNotEmpty()) {
                                item(key = "matched_people") {
                                    SearchPeopleStrip(
                                        people = suggestions.people,
                                        horizontalPad = hPad,
                                        context = context,
                                        imageLoader = imageLoader,
                                        onOpenPerson = { personId ->
                                            keyboardController?.hide()
                                            onOpenPerson(personId)
                                        }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                            if (suggestions.memories.isNotEmpty()) {
                                item(key = "matched_memories") {
                                    SearchMemoriesStrip(
                                        memories = suggestions.memories,
                                        horizontalPad = hPad,
                                        context = context,
                                        imageLoader = imageLoader,
                                        onOpenMemory = { memoryId ->
                                            keyboardController?.hide()
                                            onOpenMemory(memoryId)
                                        },
                                        onPlayMemoryWeb = { memoryId ->
                                            keyboardController?.hide()
                                            onPlayMemoryWeb(memoryId)
                                        }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                            if (suggestions.albums.isNotEmpty()) {
                                item(key = "matched_albums") {
                                    SearchAlbumsStrip(
                                        albums = suggestions.albums,
                                        horizontalPad = hPad,
                                        context = context,
                                        imageLoader = imageLoader,
                                        onOpenAlbum = { albumId ->
                                            keyboardController?.hide()
                                            onOpenAlbum(albumId)
                                        }
                                    )
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                        }

                        item(key = "results_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(
                                        if (hasMore) {
                                            R.string.photos_search_section_results_more
                                        } else {
                                            R.string.photos_search_section_results
                                        },
                                        results.size
                                    ),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isLoading) {
                                    AppCircularProgressIndicator(size = 16.dp)
                                }
                            }
                        }

                        if (isLoading && results.isEmpty()) {
                            item(key = "loading_state") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppCircularProgressIndicator(size = 28.dp)
                                }
                            }
                        } else if (!isLoading && results.isEmpty()) {
                            item(key = "empty_state") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = hPad, vertical = 32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AppGroupedCard(modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Search,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                                modifier = Modifier.size(32.dp)
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            Text(
                                                text = stringResource(R.string.photos_search_empty_title),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                textAlign = TextAlign.Center
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = stringResource(R.string.photos_search_empty_desc),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            items(
                                items = photoChunks,
                                key = { row -> row.joinToString("_") { it.id } }
                            ) { row ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 2.dp, vertical = 1.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    for (photo in row) {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                        ) {
                                            PhotoGridItem(
                                                photo = photo,
                                                imageLoader = imageLoader,
                                                onClick = {
                                                    keyboardController?.hide()
                                                    focusManager.clearFocus()
                                                    onOpenPhoto(photo, results)
                                                },
                                                onBoundsChanged = { coords -> thumbnailBounds.update(photo.id, coords) }
                                            )
                                            val origin = searchMatchOrigins[photo.id]
                                            if (origin == SearchMatchOrigin.SEMANTIC_AI || origin == SearchMatchOrigin.OCR_TEXT) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = Color.Black.copy(alpha = 0.56f),
                                                    modifier = Modifier
                                                        .align(Alignment.BottomStart)
                                                        .padding(4.dp)
                                                ) {
                                                    Text(
                                                        text = stringResource(
                                                            if (origin == SearchMatchOrigin.OCR_TEXT) {
                                                                R.string.photos_search_ai_badge_ocr
                                                            } else {
                                                                R.string.photos_search_ai_badge_semantic
                                                            }
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    repeat(adaptiveCols - row.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }

                            if (hasMore || isLoadingMore) {
                                item(key = "load_more_footer") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isLoadingMore) {
                                            AppCircularProgressIndicator(size = 24.dp)
                                        } else {
                                            AppSecondaryButton(onClick = onLoadMore) {
                                                Text(stringResource(R.string.photos_search_load_more))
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
        }
    }
}

@Composable
private fun PhotosSearchHeader(
    query: String,
    mediaFilter: PhotoSearchMediaTypeFilter,
    focusRequester: FocusRequester,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onFilterChange: (PhotoSearchMediaTypeFilter) -> Unit,
    onClose: () -> Unit
) {
    val style = LocalUiStyle.current
    val isMaterial1 = style == UiStyle.MATERIAL1
    val m1Colors = LocalMaterial1Colors.current
    val pillShape = when (style) {
        UiStyle.MATERIAL1 -> RoundedCornerShape(2.dp)
        UiStyle.MIUIX -> RoundedCornerShape(12.dp)
        else -> RoundedCornerShape(24.dp)
    }
    val containerColor = if (isMaterial1) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = MaterialTheme.colorScheme.onSurface
    val hintColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIconButton(onClick = onClose) {
                Icon(
                    imageVector = AppIcons.back(),
                    contentDescription = stringResource(R.string.photos_back_cd),
                    tint = contentColor
                )
            }
            Spacer(Modifier.width(4.dp))
            Row(
                modifier = Modifier
                    .weight(1f)
                    .widthIn(max = 680.dp)
                    .height(44.dp)
                    .then(
                        if (isMaterial1) {
                            Modifier
                                .shadow(2.dp, pillShape)
                                .clip(pillShape)
                                .background(containerColor)
                                .border(
                                    0.5.dp,
                                    Color.Black.copy(alpha = if (m1Colors.isDark) 0.28f else 0.10f),
                                    pillShape
                                )
                        } else {
                            Modifier
                                .clip(pillShape)
                                .background(containerColor)
                        }
                    )
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = AppIcons.search(),
                    contentDescription = null,
                    tint = hintColor,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.photos_search_placeholder),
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
                        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                }
                if (query.isNotEmpty()) {
                    AppIconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = AppIcons.close(),
                            contentDescription = stringResource(R.string.action_close),
                            tint = hintColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        val filterLabels = listOf(
            stringResource(R.string.photos_search_filter_all),
            stringResource(R.string.photos_search_filter_photos),
            stringResource(R.string.photos_search_filter_videos),
            stringResource(R.string.photos_search_filter_text)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            AppSegmentedTabs(
                tabs = filterLabels,
                selectedIndex = mediaFilter.ordinal,
                onSelect = { idx -> onFilterChange(PhotoSearchMediaTypeFilter.entries[idx]) },
                compact = true,
                height = 38.dp,
                onColoredBar = false,
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()
            )
        }
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        )
    }
}

@Composable
private fun SearchChipPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val style = LocalUiStyle.current
    val shape = if (style == UiStyle.MATERIAL1) RoundedCornerShape(4.dp) else RoundedCornerShape(18.dp)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SearchDateBannerCard(
    range: PickerDateRange,
    horizontalPad: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    AppGroupedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPad, vertical = 4.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.CalendarMonth,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.photos_search_date_suggestion, range.displayLabel),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun SearchPeopleStrip(
    people: List<PersonWithStats>,
    horizontalPad: androidx.compose.ui.unit.Dp,
    context: Context,
    imageLoader: ImageLoader,
    onOpenPerson: (String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = horizontalPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items = people, key = { it.person.id }) { entry ->
            val p = entry.person
            val name = p.displayName.ifBlank { p.fullName }
            val isPet = p.detectionType >= 2
            Column(
                modifier = Modifier
                    .width(76.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenPerson(p.id) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = name.take(1).ifBlank { "?" },
                        style = MaterialTheme.typography.titleMedium,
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
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (isPet) {
                        Icon(
                            imageVector = Icons.Default.Pets,
                            contentDescription = stringResource(R.string.photos_person_pet_badge),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                    }
                    Text(
                        text = name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchMemoriesStrip(
    memories: List<MemoryWithCover>,
    horizontalPad: androidx.compose.ui.unit.Dp,
    context: Context,
    imageLoader: ImageLoader,
    onOpenMemory: (String) -> Unit,
    onPlayMemoryWeb: (String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = horizontalPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items = memories, key = { it.memory.id }) { entry ->
            val mem = entry.memory
            val title = mem.title.ifBlank { mem.subtitle }.replace("\n", " ")
            val coverMaster = entry.resolvedCoverMasterId
            val webId = mem.remappedId?.takeIf { it.isNotBlank() } ?: mem.id

            Box(
                modifier = Modifier
                    .width(164.dp)
                    .height(106.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onOpenMemory(mem.id) }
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
                            quality = ICloudImageModel.Quality.THUMB
                        )
                    }
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(model).crossfade(true).build(),
                        imageLoader = imageLoader,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(32.dp).align(Alignment.Center)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.48f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.photos_search_memory_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.90f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(26.dp)
                        .clickable { onPlayMemoryWeb(webId) }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.photos_memory_play_web),
                            tint = Color.Black,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sub = mem.subtitle.trim().replace("\n", " ")
                    if (sub.isNotEmpty() && sub != title) {
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchAlbumsStrip(
    albums: List<AlbumWithStats>,
    horizontalPad: androidx.compose.ui.unit.Dp,
    context: Context,
    imageLoader: ImageLoader,
    onOpenAlbum: (String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = horizontalPad),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items = albums, key = { it.album.id }) { entry ->
            val coverMaster = entry.resolvedCoverMasterId
            Column(
                modifier = Modifier
                    .width(108.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenAlbum(entry.album.id) }
                    .padding(bottom = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    if (!coverMaster.isNullOrBlank()) {
                        val model = remember(
                            coverMaster,
                            entry.resolvedCoverThumbUrl,
                            entry.resolvedCoverUrlFetchedAt,
                            entry.resolvedCoverSessionGen
                        ) {
                            ICloudImageModel(
                                recordName = coverMaster,
                                masterId = coverMaster,
                                url = entry.resolvedCoverThumbUrl,
                                fetchedAt = entry.resolvedCoverUrlFetchedAt,
                                sessionGeneration = entry.resolvedCoverSessionGen,
                                quality = ICloudImageModel.Quality.THUMB
                            )
                        }
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(model).crossfade(true).build(),
                            imageLoader = imageLoader,
                            contentDescription = entry.album.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Collections,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = entry.album.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.photos_album_count, entry.itemCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun smartSearchIcon(type: SmartAlbumType): ImageVector = when (type) {
    SmartAlbumType.FAVORITE -> Icons.Default.Favorite
    SmartAlbumType.VIDEO -> Icons.Default.Videocam
    SmartAlbumType.LIVE -> Icons.Default.MotionPhotosOn
    SmartAlbumType.DEPTH -> Icons.Default.Portrait
    SmartAlbumType.SCREENSHOT -> Icons.Default.Screenshot
    SmartAlbumType.SELFIE -> Icons.Default.Portrait
    SmartAlbumType.PANORAMA -> Icons.Default.PanoramaHorizontal
    SmartAlbumType.SLOMO -> Icons.Default.SlowMotionVideo
    SmartAlbumType.TIMELAPSE -> Icons.Default.Timelapse
    SmartAlbumType.ANIMATED -> Icons.Default.GifBox
    SmartAlbumType.HIDDEN -> Icons.Default.VisibilityOff
}
