package app.acloudroid.qwq.feature.photos.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.acloudroid.qwq.R
import app.acloudroid.qwq.di.appContainer
import app.acloudroid.qwq.feature.photos.ai.cluster.PersonReferenceItem
import app.acloudroid.qwq.feature.photos.ai.cluster.PersonReferenceSnapshot
import app.acloudroid.qwq.feature.photos.ai.cluster.PersonReferenceSource
import app.acloudroid.qwq.feature.photos.ai.cluster.PersonReviewCandidate
import app.acloudroid.qwq.feature.photos.ai.cluster.PersonReviewKind
import app.acloudroid.qwq.feature.photos.data.PhotoCollectionsRepo
import app.acloudroid.qwq.feature.photos.data.SmartAlbumType
import app.acloudroid.qwq.feature.photos.data.db.AlbumWithStats
import app.acloudroid.qwq.feature.photos.data.db.MemoryWithCover
import app.acloudroid.qwq.feature.photos.data.db.PersonWithStats
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageModel
import app.acloudroid.qwq.ui.HideSystemBars
import app.acloudroid.qwq.ui.component.applyHardenedICloudDefaults
import app.acloudroid.qwq.ui.component.handleICloudShouldOverrideUrlLoading
import app.acloudroid.qwq.ui.component.isTrustedInitialICloudWebUrl
import app.acloudroid.qwq.util.AppleUrlPolicy
import app.acloudroid.qwq.ui.design.AppAlertDialog
import app.acloudroid.qwq.ui.design.AppBottomSheet
import app.acloudroid.qwq.ui.design.AppCircularProgressIndicator
import app.acloudroid.qwq.ui.design.AppGroupDivider
import app.acloudroid.qwq.ui.design.AppGroupedCard
import app.acloudroid.qwq.ui.design.AppIconButton
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.design.AppPrimaryButton
import app.acloudroid.qwq.ui.design.AppScaffold
import app.acloudroid.qwq.ui.design.AppSecondaryButton
import app.acloudroid.qwq.ui.design.AppSmallTopBar
import app.acloudroid.qwq.ui.design.AppTextActionButton
import app.acloudroid.qwq.ui.design.AppTextField
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.UiStyle
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PhotosCollectionDetailScreen(
    route: PhotosDetailRoute,
    photos: List<PhotoAssetEntity>,
    albumsWithStats: List<AlbumWithStats>,
    people: List<PersonWithStats>,
    unnamedPeople: List<PersonWithStats> = emptyList(),
    memories: List<MemoryWithCover>,
    isRefreshing: Boolean,
    hasMore: Boolean,
    isMutating: Boolean,
    isViewerOpen: Boolean,
    pickerLibraryPhotos: List<PhotoAssetEntity>,
    imageLoader: ImageLoader,
    thumbnailBounds: ThumbnailBoundsTracker,
    rootCoords: LayoutCoordinates?,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenPhoto: (PhotoAssetEntity, List<PhotoAssetEntity>) -> Unit,
    onLoadPickerPhotos: () -> Unit,
    onAddPhotosToAlbum: (String, List<String>) -> Unit,
    onRemovePhotosFromAlbum: (String, List<String>) -> Unit,
    onBatchShare: (List<PhotoAssetEntity>) -> Unit = {},
    onBatchDownload: (List<PhotoAssetEntity>) -> Unit = {},
    onBatchAddToAlbum: (List<String>) -> Unit = {},
    onBatchSetFavorite: (List<PhotoAssetEntity>, Boolean) -> Unit = { _, _ -> },
    onBatchTrash: (List<String>) -> Unit = {},
    onPlayMemoryWeb: (String) -> Unit,
    onRenamePerson: (String, String) -> Unit = { _, _ -> },
    onMergePersons: (String, String) -> Unit = { _, _ -> },
    onRejectAssetsFromPerson: (String, List<String>, String) -> Unit = { _, _, _ -> },
    onReassignAssetsToPerson: (List<String>, String?, String) -> Unit = { _, _, _ -> },
    onDismissUnnamedPerson: (String) -> Unit = {},
    personReferences: PersonReferenceSnapshot? = null,
    onLoadPersonReferences: (String) -> Unit = {},
    onAddPersonReferenceAssets: (String, List<String>) -> Unit = { _, _ -> },
    onRemovePersonReferenceFace: (String, String) -> Unit = { _, _ -> },
    onRestorePersonCloudSeed: (String) -> Unit = {},
    onReconcilePersonByReferences: (String) -> Unit = {},
    personReviewCandidates: List<PersonReviewCandidate> = emptyList(),
    onLoadPersonReviewCandidates: (String) -> Unit = {},
    onConfirmReviewCandidate: (String, PersonReviewCandidate) -> Unit = { _, _ -> },
    onRejectReviewCandidate: (String, PersonReviewCandidate) -> Unit = { _, _ -> },
    onSkipReviewCandidate: (PersonReviewCandidate) -> Unit = {},
    onSetPersonCover: (String, String) -> Unit = { _, _ -> },
    onResetPersonCover: (String) -> Unit = {}
) {
    val isMiuix = LocalUiStyle.current == UiStyle.MIUIX
    val surfaceBg = if (isMiuix) MiuixTheme.colorScheme.surface else MaterialTheme.colorScheme.background

    val albumItem = remember(route, albumsWithStats) {
        (route as? PhotosDetailRoute.UserAlbum)?.let { ua ->
            albumsWithStats.firstOrNull { it.album.id == ua.albumId }
        }
    }
    val allPeopleCombined = remember(people, unnamedPeople) { people + unnamedPeople }
    val personItem = remember(route, allPeopleCombined) {
        (route as? PhotosDetailRoute.Person)?.let { p ->
            allPeopleCombined.firstOrNull { it.person.id == p.personId }
        }
    }
    val personDisplayTitle = remember(personItem, unnamedPeople) {
        val raw = personItem?.person?.displayName?.ifBlank { personItem.person.fullName }.orEmpty()
        if (raw.isNotBlank()) {
            raw
        } else if (personItem != null) {
            val idx = unnamedPeople.indexOfFirst { it.person.id == personItem.person.id }.coerceAtLeast(0)
            "" to idx
        } else {
            ""
        }
    }.let { v ->
        when (v) {
            is String -> v
            is Pair<*, *> -> {
                val idx = (v.second as Int) + 1
                if (personItem?.person?.detectionType ?: 0 >= 2) {
                    stringResource(R.string.photos_people_unnamed_pet_name, idx)
                } else {
                    stringResource(R.string.photos_people_unnamed_name, idx)
                }
            }
            else -> ""
        }
    }
    val memoryItem = remember(route, memories) {
        (route as? PhotosDetailRoute.Memory)?.let { m ->
            memories.firstOrNull { it.memory.id == m.memoryId }
        }
    }

    val title = when (route) {
        is PhotosDetailRoute.SmartAlbum -> stringResource(smartTitleRes(route.type))
        is PhotosDetailRoute.UserAlbum -> albumItem?.album?.name ?: stringResource(R.string.photos_subtab_albums)
        is PhotosDetailRoute.Person -> personDisplayTitle.ifBlank { stringResource(R.string.photos_subtab_people) }
        is PhotosDetailRoute.Memory -> (memoryItem?.memory?.title?.ifBlank { memoryItem.memory.subtitle }
            ?: stringResource(R.string.photos_subtab_memories)).replace("\n", "")
    }

    val isEditableUserAlbum = route is PhotosDetailRoute.UserAlbum
    val isEditablePersonDetail = route is PhotosDetailRoute.Person && personItem != null
    var selectionMode by remember(route) { mutableStateOf(false) }
    val selectedIds = remember(route) { mutableStateListOf<String>() }
    var detailTrashConfirmIds by remember(route) { mutableStateOf<List<String>>(emptyList()) }
    var showAddPhotosSheet by remember { mutableStateOf(false) }
    var showRenamePersonDialog by remember { mutableStateOf(false) }
    var showMergePersonSheet by remember { mutableStateOf(false) }
    var showReassignPersonSheet by remember { mutableStateOf(false) }
    var showDismissPersonDialog by remember { mutableStateOf(false) }
    var showReferencesSheet by remember { mutableStateOf(false) }
    var showReferencePickerSheet by remember { mutableStateOf(false) }
    var showCoverPickerSheet by remember { mutableStateOf(false) }
    var showReviewCompareDialog by remember { mutableStateOf(false) }
    var reviewBannerDismissed by remember(route) { mutableStateOf(false) }
    val isUnnamedPerson = personItem != null &&
        personItem.person.verifiedType == 0 &&
        personItem.person.displayName.isBlank() &&
        personItem.person.fullName.isBlank()

    LaunchedEffect(route, isUnnamedPerson) {
        if (route is PhotosDetailRoute.Person && !isUnnamedPerson) {
            onLoadPersonReviewCandidates(route.personId)
        }
    }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    // Enter / predictive-back / commit-exit animation states (aligned with PhotosSearchOverlay)
    val enterProgress = remember(route) { Animatable(0f) }
    var isClosing by remember(route) { mutableStateOf(false) }
    var closingFromGesture by remember(route) { mutableStateOf(false) }
    var closeCommitStartProgress by remember(route) { mutableStateOf(0f) }
    val exitProgress = remember(route) { Animatable(0f) }
    var closeGestureProgress by remember(route) { mutableStateOf<Float?>(null) }
    var closeGestureEdge by remember(route) { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var backAnimJob by remember(route) { mutableStateOf<Job?>(null) }

    LaunchedEffect(route) {
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 460f
            )
        )
    }

    fun closeWithAnimation(fromGestureProgress: Float? = null) {
        if (isClosing) return
        isClosing = true
        closingFromGesture = fromGestureProgress != null && fromGestureProgress > 0.001f
        closeCommitStartProgress = (fromGestureProgress ?: 0f).coerceIn(0f, 1f)
        closeGestureProgress = null
        backAnimJob?.cancel()
        backAnimJob = scope.launch {
            exitProgress.snapTo(0f)
            exitProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (closingFromGesture) 170 else 155,
                    easing = FastOutLinearInEasing
                )
            )
            onBack()
        }
    }

    PredictiveBackHandler(
        enabled = !isClosing && !isViewerOpen && !showAddPhotosSheet && !showMergePersonSheet && !showReassignPersonSheet && !showRenamePersonDialog && !showDismissPersonDialog && !showReferencesSheet && !showReferencePickerSheet && !showCoverPickerSheet && !showReviewCompareDialog
    ) { flow ->
        val closingOverlay = !selectionMode
        var lastProgress = 0f
        try {
            flow.collect { backEvent ->
                lastProgress = backEvent.progress.coerceIn(0f, 1f)
                if (closingOverlay) {
                    closeGestureEdge = backEvent.swipeEdge
                    closeGestureProgress = lastProgress
                }
            }
            if (selectionMode) {
                selectionMode = false
                selectedIds.clear()
            } else {
                closeWithAnimation(lastProgress)
            }
        } catch (e: CancellationException) {
            if (closingOverlay) {
                val from = closeGestureProgress ?: lastProgress
                backAnimJob?.cancel()
                backAnimJob = scope.launch {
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
    val maxCornerPx = with(density) { 28.dp.toPx() }
    val enterCornerPx = with(density) { 20.dp.toPx() }
    val maxShadowPx = with(density) { 18.dp.toPx() }

    val openT = enterProgress.value.coerceIn(0f, 1f)
    val gestureP = closeGestureProgress?.coerceIn(0f, 1f)
    val exitT = exitProgress.value.coerceIn(0f, 1f)
    val edgeSign = if (closeGestureEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f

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
                        }
                    }
                }
        ) {
        AppScaffold(
            topBar = {
                AppSmallTopBar(
                    title = if (selectionMode) {
                        stringResource(R.string.photos_selected_count, selectedIds.size)
                    } else {
                        title
                    },
                    subtitle = if (!selectionMode && photos.isNotEmpty()) {
                        stringResource(R.string.photos_album_count, photos.size)
                    } else {
                        ""
                    },
                    navigationIcon = {
                        AppIconButton(
                            onClick = {
                                if (selectionMode) {
                                    selectionMode = false
                                    selectedIds.clear()
                                } else {
                                    closeWithAnimation()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = if (selectionMode) AppIcons.close() else AppIcons.back(),
                                contentDescription = stringResource(R.string.photos_back_cd)
                            )
                        }
                    },
                    actions = {
                        if (selectionMode && route is PhotosDetailRoute.Person) {
                            AppTextActionButton(
                                text = stringResource(R.string.photos_person_action_set_reference),
                                enabled = selectedIds.isNotEmpty() && !isMutating,
                                onClick = {
                                    onAddPersonReferenceAssets(route.personId, selectedIds.toList())
                                    selectedIds.clear()
                                    selectionMode = false
                                }
                            )
                            AppTextActionButton(
                                text = stringResource(R.string.photos_person_action_not_this, title),
                                enabled = selectedIds.isNotEmpty() && !isMutating,
                                onClick = {
                                    onRejectAssetsFromPerson(route.personId, selectedIds.toList(), title)
                                    selectedIds.clear()
                                    selectionMode = false
                                }
                            )
                            AppTextActionButton(
                                text = stringResource(R.string.photos_person_action_reassign),
                                enabled = selectedIds.isNotEmpty() && !isMutating,
                                onClick = { showReassignPersonSheet = true }
                            )
                        } else if (selectionMode) {
                            val allSelected = photos.isNotEmpty() && selectedIds.size >= photos.size
                            AppTextActionButton(
                                text = stringResource(
                                    if (allSelected) R.string.photos_action_deselect_all else R.string.photos_action_select_all
                                ),
                                enabled = photos.isNotEmpty(),
                                onClick = {
                                    if (allSelected) {
                                        selectedIds.clear()
                                    } else {
                                        selectedIds.clear()
                                        selectedIds.addAll(photos.map { it.id })
                                    }
                                }
                            )
                        } else {
                            if (isEditableUserAlbum) {
                                AppIconButton(
                                    onClick = {
                                        onLoadPickerPhotos()
                                        showAddPhotosSheet = true
                                    },
                                    tooltip = stringResource(R.string.photos_action_add_photos)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = stringResource(R.string.photos_action_add_photos)
                                    )
                                }
                            }
                            if (isEditablePersonDetail) {
                                AppTextActionButton(
                                    text = stringResource(R.string.photos_person_action_change_cover),
                                    enabled = !isMutating,
                                    onClick = {
                                        onLoadPickerPhotos()
                                        showCoverPickerSheet = true
                                    }
                                )
                            }
                            if (photos.isNotEmpty()) {
                                AppTextActionButton(
                                    text = stringResource(R.string.photos_action_select),
                                    onClick = {
                                        selectionMode = true
                                        selectedIds.clear()
                                    }
                                )
                            }
                            AppIconButton(
                                onClick = onRefresh,
                                enabled = !isRefreshing,
                                tooltip = stringResource(R.string.photos_refresh_cd)
                            ) {
                                if (isRefreshing) {
                                    AppCircularProgressIndicator(size = 20.dp)
                                } else {
                                    Icon(
                                        imageVector = AppIcons.refresh(),
                                        contentDescription = stringResource(R.string.photos_refresh_cd)
                                    )
                                }
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val adaptiveCols = (maxWidth.value / 145f).toInt().coerceIn(3, 8)
                val isWidePane = maxWidth >= 600.dp
                val photoChunks = remember(photos, adaptiveCols) { photos.chunked(adaptiveCols) }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = innerPadding.calculateTopPadding(),
                        bottom = contentPadding.calculateBottomPadding() + 24.dp
                    )
                ) {
                    if (route is PhotosDetailRoute.Memory && memoryItem != null) {
                        item(key = "memory_header") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = if (isWidePane) 20.dp else 16.dp, vertical = 10.dp)
                            ) {
                                AppGroupedCard(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                                    val targetWebId = memoryItem.memory.remappedId?.takeIf { it.isNotBlank() }
                                        ?: memoryItem.memory.id
                                    if (isWidePane) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                                        ) {
                                            if (memoryItem.memory.subtitle.isNotBlank()) {
                                                Text(
                                                    text = memoryItem.memory.subtitle,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            } else {
                                                Spacer(Modifier.weight(1f))
                                            }
                                            AppPrimaryButton(onClick = { onPlayMemoryWeb(targetWebId) }) {
                                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.photos_memory_play_web))
                                            }
                                        }
                                    } else {
                                        Column(modifier = Modifier.padding(16.dp)) {
                                            if (memoryItem.memory.subtitle.isNotBlank()) {
                                                Text(
                                                    text = memoryItem.memory.subtitle,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Spacer(Modifier.height(10.dp))
                                            }
                                            AppPrimaryButton(
                                                onClick = { onPlayMemoryWeb(targetWebId) },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.photos_memory_play_web))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                if (route is PhotosDetailRoute.Person && personItem != null) {
                    item(key = "person_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (personItem.person.detectionType >= 2) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Pets, null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                stringResource(R.string.photos_person_pet_badge),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(6.dp))
                                }
                                if (!isUnnamedPerson) {
                                    AppTextActionButton(
                                        text = stringResource(R.string.photos_person_action_references),
                                        enabled = !isMutating,
                                        onClick = {
                                            onLoadPersonReferences(route.personId)
                                            showReferencesSheet = true
                                        }
                                    )
                                    AppTextActionButton(
                                        text = stringResource(R.string.photos_person_action_rename),
                                        enabled = !isMutating,
                                        onClick = { showRenamePersonDialog = true }
                                    )
                                    AppTextActionButton(
                                        text = stringResource(R.string.photos_person_action_merge),
                                        enabled = !isMutating && allPeopleCombined.size > 1,
                                        onClick = { showMergePersonSheet = true }
                                    )
                                }
                            }
                            if (isUnnamedPerson) {
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AppTextActionButton(
                                        text = stringResource(R.string.photos_person_action_references),
                                        enabled = !isMutating,
                                        onClick = {
                                            onLoadPersonReferences(route.personId)
                                            showReferencesSheet = true
                                        }
                                    )
                                    AppTextActionButton(
                                        text = stringResource(R.string.photos_person_action_rename),
                                        enabled = !isMutating,
                                        onClick = { showRenamePersonDialog = true }
                                    )
                                    AppTextActionButton(
                                        text = stringResource(R.string.photos_person_action_merge),
                                        enabled = !isMutating && allPeopleCombined.size > 1,
                                        onClick = { showMergePersonSheet = true }
                                    )
                                    Spacer(Modifier.weight(1f))
                                    AppTextActionButton(
                                        text = stringResource(R.string.photos_person_action_not_person),
                                        enabled = !isMutating,
                                        onClick = { showDismissPersonDialog = true }
                                    )
                                }
                            }
                        }
                    }
                }

                if (route is PhotosDetailRoute.Person && personItem != null && !isUnnamedPerson && !reviewBannerDismissed && personReviewCandidates.isNotEmpty()) {
                    item(key = "person_review_banner") {
                        val currentCandidate = personReviewCandidates.first()
                        PersonReviewBanner(
                            personTitle = title,
                            candidate = currentCandidate,
                            remainingCount = personReviewCandidates.size,
                            imageLoader = imageLoader,
                            onOpenCompare = { showReviewCompareDialog = true },
                            onConfirm = { onConfirmReviewCandidate(route.personId, currentCandidate) },
                            onReject = { onRejectReviewCandidate(route.personId, currentCandidate) },
                            onDismissBanner = { reviewBannerDismissed = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .padding(bottom = 10.dp)
                        )
                    }
                }

                if (photos.isEmpty()) {
                    item(key = "detail_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 56.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isRefreshing) {
                                AppCircularProgressIndicator(size = 28.dp)
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (route is PhotosDetailRoute.Person) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(32.dp)
                                        )
                                        Spacer(Modifier.height(10.dp))
                                    }
                                    Text(
                                        text = stringResource(
                                            if (route is PhotosDetailRoute.Person) {
                                                R.string.photos_person_empty_photos
                                            } else {
                                                R.string.photos_album_empty_detail
                                            }
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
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
                                val isSelected = selectedIds.contains(photo.id)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                ) {
                                    PhotoGridItem(
                                        photo = photo,
                                        imageLoader = imageLoader,
                                        selectionMode = selectionMode,
                                        isSelected = isSelected,
                                        onClick = {
                                            if (selectionMode) {
                                                if (isSelected) selectedIds.remove(photo.id) else selectedIds.add(photo.id)
                                            } else {
                                                onOpenPhoto(photo, photos)
                                            }
                                        },
                                        onLongClick = {
                                            if (!selectionMode) {
                                                selectionMode = true
                                                selectedIds.clear()
                                            }
                                            if (!selectedIds.contains(photo.id)) {
                                                selectedIds.add(photo.id)
                                            }
                                        },
                                        onBoundsChanged = { coords -> thumbnailBounds.update(photo.id, coords) }
                                    )
                                }
                            }
                            repeat(adaptiveCols - row.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    if (hasMore && (route is PhotosDetailRoute.UserAlbum || route is PhotosDetailRoute.SmartAlbum)) {
                        item(key = "load_more_${photos.size}") {
                            LaunchedEffect(photos.size, hasMore) {
                                if (hasMore && !isRefreshing) {
                                    onLoadMore()
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isRefreshing) {
                                    AppCircularProgressIndicator(size = 24.dp)
                                } else {
                                    AppSecondaryButton(onClick = onLoadMore) {
                                        Text(stringResource(R.string.photos_refresh_cd))
                                    }
                                }
                            }
                        }
                    }
                }
                }

                val selectedPhotos = remember(photos, selectedIds.toList()) {
                    if (selectedIds.isEmpty()) emptyList()
                    else {
                        val set = selectedIds.toSet()
                        photos.filter { it.id in set }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = selectionMode && selectedPhotos.isNotEmpty(),
                    enter = androidx.compose.animation.slideInVertically(initialOffsetY = { it }) + androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.slideOutVertically(targetOffsetY = { it }) + androidx.compose.animation.fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .padding(bottom = contentPadding.calculateBottomPadding())
                ) {
                    val allFav = selectedPhotos.isNotEmpty() && selectedPhotos.all { it.isFavorite }
                    PhotosBatchActionBar(
                        selectedCount = selectedPhotos.size,
                        allFavorited = allFav,
                        enabled = !isMutating,
                        onShare = { onBatchShare(selectedPhotos) },
                        onDownload = {
                            val targets = selectedPhotos.toList()
                            selectedIds.clear()
                            selectionMode = false
                            onBatchDownload(targets)
                        },
                        onAddToAlbum = {
                            val ids = selectedIds.toList()
                            selectedIds.clear()
                            selectionMode = false
                            onBatchAddToAlbum(ids)
                        },
                        onToggleFavorite = {
                            val targets = selectedPhotos.toList()
                            val nextFav = !allFav
                            selectedIds.clear()
                            selectionMode = false
                            onBatchSetFavorite(targets, nextFav)
                        },
                        onRemoveFromAlbum = if (route is PhotosDetailRoute.UserAlbum) {
                            {
                                val ids = selectedIds.toList()
                                selectedIds.clear()
                                selectionMode = false
                                onRemovePhotosFromAlbum(route.albumId, ids)
                            }
                        } else {
                            null
                        },
                        onDelete = {
                            detailTrashConfirmIds = selectedIds.toList()
                        }
                    )
                }
            }
        }
        }
    }

    if (detailTrashConfirmIds.isNotEmpty()) {
        val targets = detailTrashConfirmIds
        AppAlertDialog(
            onDismissRequest = { detailTrashConfirmIds = emptyList() },
            title = stringResource(R.string.photos_delete_confirm_title),
            summary = stringResource(R.string.photos_delete_confirm_message, targets.size),
            confirmText = stringResource(R.string.photos_action_delete),
            isDestructive = true,
            onConfirm = {
                detailTrashConfirmIds = emptyList()
                selectedIds.clear()
                selectionMode = false
                onBatchTrash(targets)
            },
            dismissText = stringResource(R.string.photos_action_cancel),
            onDismiss = { detailTrashConfirmIds = emptyList() }
        )
    }

    if (showAddPhotosSheet && route is PhotosDetailRoute.UserAlbum) {
        PhotoMultiPickerSheet(
            libraryPhotos = pickerLibraryPhotos,
            existingIds = photos.map { it.id }.toSet(),
            imageLoader = imageLoader,
            onDismiss = { showAddPhotosSheet = false },
            onConfirm = { pickedIds ->
                showAddPhotosSheet = false
                onAddPhotosToAlbum(route.albumId, pickedIds)
            }
        )
    }

    if (showRenamePersonDialog && route is PhotosDetailRoute.Person && personItem != null) {
        var draft by remember(personItem.person.id) {
            mutableStateOf(personItem.person.displayName.ifBlank { personItem.person.fullName })
        }
        AppAlertDialog(
            onDismissRequest = { showRenamePersonDialog = false },
            title = stringResource(R.string.photos_person_rename_title),
            confirmText = stringResource(R.string.action_save),
            confirmEnabled = draft.isNotBlank() && !isMutating,
            onConfirm = {
                showRenamePersonDialog = false
                onRenamePerson(route.personId, draft.trim())
            },
            dismissText = stringResource(R.string.action_cancel)
        ) {
            AppTextField(
                value = draft,
                onValueChange = { draft = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showDismissPersonDialog && route is PhotosDetailRoute.Person) {
        AppAlertDialog(
            onDismissRequest = { showDismissPersonDialog = false },
            title = stringResource(R.string.photos_person_dismiss_title),
            summary = stringResource(R.string.photos_person_dismiss_message),
            confirmText = stringResource(R.string.photos_person_dismiss_confirm),
            dismissText = stringResource(R.string.photos_action_cancel),
            isDestructive = true,
            onConfirm = {
                showDismissPersonDialog = false
                onDismissUnnamedPerson(route.personId)
            }
        )
    }

    if (showMergePersonSheet && route is PhotosDetailRoute.Person) {
        PersonTargetPickerSheet(
            show = true,
            title = stringResource(R.string.photos_person_merge_title, title),
            candidates = allPeopleCombined.filter { it.person.id != route.personId },
            unnamedPeople = unnamedPeople,
            imageLoader = imageLoader,
            onDismiss = { showMergePersonSheet = false },
            onSelect = { targetId ->
                showMergePersonSheet = false
                onMergePersons(route.personId, targetId)
            }
        )
    }

    if (showReassignPersonSheet && route is PhotosDetailRoute.Person) {
        PersonTargetPickerSheet(
            show = true,
            title = stringResource(R.string.photos_person_reassign_title),
            candidates = allPeopleCombined.filter { it.person.id != route.personId },
            unnamedPeople = unnamedPeople,
            imageLoader = imageLoader,
            onDismiss = { showReassignPersonSheet = false },
            onSelect = { targetId ->
                showReassignPersonSheet = false
                onReassignAssetsToPerson(selectedIds.toList(), route.personId, targetId)
                selectedIds.clear()
                selectionMode = false
            }
        )
    }

    if (showReferencesSheet && route is PhotosDetailRoute.Person) {
        val activeSnapshot = personReferences?.takeIf { it.personId == route.personId }
        PersonReferenceManagerSheet(
            personTitle = title,
            snapshot = activeSnapshot,
            personPhotos = photos,
            isMutating = isMutating,
            imageLoader = imageLoader,
            onDismiss = { showReferencesSheet = false },
            onAddReferenceClick = {
                onLoadPickerPhotos()
                showReferencePickerSheet = true
            },
            onRemoveReference = { faceId ->
                onRemovePersonReferenceFace(route.personId, faceId)
            },
            onRestoreCloudSeed = {
                onRestorePersonCloudSeed(route.personId)
            },
            onReconcile = {
                onReconcilePersonByReferences(route.personId)
            }
        )
    }

    if (showReferencePickerSheet && route is PhotosDetailRoute.Person) {
        PersonReferencePhotoPickerSheet(
            personPhotos = photos,
            libraryPhotos = pickerLibraryPhotos,
            existingRefAssetIds = personReferences
                ?.takeIf { it.personId == route.personId }
                ?.items
                ?.filter { it.source == PersonReferenceSource.MANUAL }
                ?.map { it.assetId }
                ?.toSet()
                .orEmpty(),
            imageLoader = imageLoader,
            onDismiss = { showReferencePickerSheet = false },
            onConfirm = { pickedIds ->
                showReferencePickerSheet = false
                onAddPersonReferenceAssets(route.personId, pickedIds)
            }
        )
    }

    if (showCoverPickerSheet && route is PhotosDetailRoute.Person && personItem != null) {
        val hasCustomCover = personItem.person.localAvatarPath
            ?.let { it.isNotBlank() && java.io.File(it).name.startsWith("cover_") } == true
        PersonCoverPhotoPickerSheet(
            personPhotos = photos,
            libraryPhotos = pickerLibraryPhotos,
            canResetToDefault = hasCustomCover,
            imageLoader = imageLoader,
            onDismiss = { showCoverPickerSheet = false },
            onSelectPhoto = { assetId ->
                showCoverPickerSheet = false
                onSetPersonCover(route.personId, assetId)
            },
            onResetToDefault = {
                showCoverPickerSheet = false
                onResetPersonCover(route.personId)
            }
        )
    }

    if (showReviewCompareDialog && route is PhotosDetailRoute.Person && personItem != null) {
        val currentCandidate = personReviewCandidates.firstOrNull()
        if (currentCandidate == null) {
            LaunchedEffect(Unit) { showReviewCompareDialog = false }
        } else {
            PersonReviewCompareDialog(
                personItem = personItem,
                personTitle = title,
                candidate = currentCandidate,
                remainingCount = personReviewCandidates.size,
                imageLoader = imageLoader,
                onDismiss = { showReviewCompareDialog = false },
                onConfirm = { onConfirmReviewCandidate(route.personId, currentCandidate) },
                onReject = { onRejectReviewCandidate(route.personId, currentCandidate) },
                onSkip = { onSkipReviewCandidate(currentCandidate) }
            )
        }
    }
}

@Composable
private fun PersonReviewBanner(
    personTitle: String,
    candidate: PersonReviewCandidate,
    remainingCount: Int,
    imageLoader: ImageLoader,
    onOpenCompare: () -> Unit,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val subtitleText = when (candidate.kind) {
        PersonReviewKind.NEAR_MISS_UNASSIGNED ->
            stringResource(R.string.photos_person_review_near_miss_sub, remainingCount)
        PersonReviewKind.LOW_CONFIDENCE_MEMBER ->
            stringResource(R.string.photos_person_review_low_conf_sub, remainingCount)
    }

    AppGroupedCard(modifier = modifier) {
        AnimatedContent(
            targetState = candidate,
            label = "person_review_banner_item"
        ) { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenCompare)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    val av = item.avatarPath?.takeIf { it.isNotBlank() }
                    if (av != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(java.io.File(av)).build(),
                            imageLoader = imageLoader,
                            contentDescription = personTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(personTitle.take(1), fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.photos_person_review_question, personTitle),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable(onClick = onConfirm),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = stringResource(R.string.photos_person_review_yes),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .clickable(onClick = onReject),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.photos_person_review_no),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PersonReviewCompareDialog(
    personItem: PersonWithStats,
    personTitle: String,
    candidate: PersonReviewCandidate,
    remainingCount: Int,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
    onSkip: () -> Unit
) {
    val context = LocalContext.current
    val compactHeight = LocalConfiguration.current.screenHeightDp < 720
    val heroSize = if (compactHeight) 144.dp else 188.dp
    val ringSize = if (compactHeight) 124.dp else 164.dp
    val compareAvatarSize = if (compactHeight) 48.dp else 56.dp
    val repository = remember(context) { context.appContainer().photoRepository }

    // Bridge all changing values through Snapshot States so portaled Miuix OverlayDialog
    // content hosted in the root MiuixPopupHost always observes changes and recomposes
    // immediately even if AppAlertDialog itself is skipped by Compose strong skipping.
    val personItemState = rememberUpdatedState(personItem)
    val personTitleState = rememberUpdatedState(personTitle)
    val candidateState = rememberUpdatedState(candidate)
    val remainingCountState = rememberUpdatedState(remainingCount)
    val onConfirmState = rememberUpdatedState(onConfirm)
    val onRejectState = rememberUpdatedState(onReject)
    val onSkipState = rememberUpdatedState(onSkip)

    var fullPhotoAsset by remember(candidate.assetId) { mutableStateOf<PhotoAssetEntity?>(null) }
    var showFullPhotoPreview by remember(candidate.assetId) { mutableStateOf(false) }

    LaunchedEffect(candidate.assetId) {
        fullPhotoAsset = runCatching {
            repository.getPhotosByIds(listOf(candidate.assetId)).firstOrNull()
        }.getOrNull()
    }
    val fullPhotoAssetState = rememberUpdatedState(fullPhotoAsset)

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.photos_person_review_dialog_title),
        dismissText = stringResource(R.string.action_cancel),
        contentKey = Pair(candidate.faceId, remainingCount)
    ) {
        val activeCandidate = candidateState.value
        val activeRemaining = remainingCountState.value
        val activePerson = personItemState.value.person
        val activeTitle = personTitleState.value
        val activeFullPhoto = fullPhotoAssetState.value

        AnimatedContent(
            targetState = activeCandidate,
            label = "person_review_dialog_item"
        ) { item ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(heroSize)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .clickable(enabled = activeFullPhoto != null) {
                            showFullPhotoPreview = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val av = item.avatarPath?.takeIf { it.isNotBlank() }
                    if (av != null) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(java.io.File(av)).build(),
                            imageLoader = imageLoader,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(ringSize)
                            .border(1.5.dp, Color.White.copy(alpha = 0.78f), CircleShape)
                    )
                    if (activeFullPhoto != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.62f),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.photos_person_review_tap_full_photo),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(if (compactHeight) 10.dp else 14.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(compareAvatarSize)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(activeTitle.take(1), fontWeight = FontWeight.Bold)
                        val localPath = activePerson.localAvatarPath?.takeIf { it.isNotBlank() && java.io.File(it).exists() }
                        val cropUrl = activePerson.faceCropUrl
                        val cropId = activePerson.faceCropId
                        if (localPath != null) {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(java.io.File(localPath)).build(),
                                imageLoader = imageLoader,
                                contentDescription = activeTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (!cropUrl.isNullOrBlank() && !cropId.isNullOrBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(cropUrl)
                                    .memoryCacheKey("facecrop_$cropId")
                                    .diskCacheKey("facecrop_$cropId")
                                    .build(),
                                imageLoader = imageLoader,
                                contentDescription = activeTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(compareAvatarSize)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        val av = item.avatarPath?.takeIf { it.isNotBlank() }
                        if (av != null) {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(java.io.File(av)).build(),
                                imageLoader = imageLoader,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when (item.kind) {
                        PersonReviewKind.NEAR_MISS_UNASSIGNED ->
                            stringResource(R.string.photos_person_review_near_miss_sub, activeRemaining)
                        PersonReviewKind.LOW_CONFIDENCE_MEMBER ->
                            stringResource(R.string.photos_person_review_low_conf_sub, activeRemaining)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(if (compactHeight) 10.dp else 14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = { onConfirmState.value() })
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.photos_person_review_yes),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = { onRejectState.value() })
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.photos_person_review_no),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = { onSkipState.value() })
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.HelpOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.photos_person_review_skip),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }

    val previewAsset = fullPhotoAsset
    if (showFullPhotoPreview && previewAsset != null) {
        Dialog(
            onDismissRequest = { showFullPhotoPreview = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { showFullPhotoPreview = false }
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Fast cached thumbnail base layer so the full uncropped frame appears immediately.
                AsyncImage(
                    model = ICloudImageModel.fromEntity(previewAsset, ICloudImageModel.Quality.THUMB)
                        .copy(cacheOnly = true),
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                // Full uncropped medium-resolution layer (no crop/zoom distortion).
                AsyncImage(
                    model = ICloudImageModel.fromEntity(previewAsset, ICloudImageModel.Quality.MEDIUM),
                    imageLoader = imageLoader,
                    contentDescription = previewAsset.filename,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(top = 40.dp, end = 16.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f))
                        .clickable { showFullPhotoPreview = false },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PersonReferenceManagerSheet(
    personTitle: String,
    snapshot: PersonReferenceSnapshot?,
    personPhotos: List<PhotoAssetEntity>,
    isMutating: Boolean,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onAddReferenceClick: () -> Unit,
    onRemoveReference: (String) -> Unit,
    onRestoreCloudSeed: () -> Unit,
    onReconcile: () -> Unit
) {
    val context = LocalContext.current
    val photosById = remember(personPhotos) { personPhotos.associateBy { it.id } }

    AppBottomSheet(
        show = true,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.photos_person_ref_sheet_title, personTitle)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.photos_person_ref_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppPrimaryButton(
                    enabled = !isMutating,
                    onClick = onAddReferenceClick
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.photos_person_ref_add))
                }
                AppSecondaryButton(
                    enabled = !isMutating,
                    onClick = onReconcile
                ) {
                    Text(stringResource(R.string.photos_person_ref_reconcile))
                }
            }
            if (snapshot?.hasExcludedCloudSeed == true) {
                Spacer(Modifier.height(6.dp))
                AppTextActionButton(
                    text = stringResource(R.string.photos_person_ref_restore_cloud),
                    enabled = !isMutating,
                    onClick = onRestoreCloudSeed
                )
            }
            Spacer(Modifier.height(12.dp))

            val items = snapshot?.items
            if (items == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AppCircularProgressIndicator(size = 24.dp)
                }
            } else if (items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.photos_person_ref_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                val rows = remember(items) { items.chunked(3) }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = rows, key = { r -> r.joinToString("_") { it.faceId } }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            for (ref in row) {
                                PersonReferenceGridCard(
                                    item = ref,
                                    fallbackPhoto = photosById[ref.assetId],
                                    imageLoader = imageLoader,
                                    enabled = !isMutating,
                                    onRemove = { onRemoveReference(ref.faceId) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                )
                            }
                            repeat(3 - row.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonReferenceGridCard(
    item: PersonReferenceItem,
    fallbackPhoto: PhotoAssetEntity?,
    imageLoader: ImageLoader,
    enabled: Boolean,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val badgeText = when (item.source) {
        PersonReferenceSource.CLOUD_SEED -> stringResource(R.string.photos_person_ref_badge_cloud)
        PersonReferenceSource.MANUAL -> stringResource(R.string.photos_person_ref_badge_manual)
        PersonReferenceSource.AUTO -> stringResource(R.string.photos_person_ref_badge_auto)
    }
    val badgeBg = when (item.source) {
        PersonReferenceSource.CLOUD_SEED -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f)
        PersonReferenceSource.MANUAL -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f)
        PersonReferenceSource.AUTO -> Color.Black.copy(alpha = 0.62f)
    }
    val badgeFg = when (item.source) {
        PersonReferenceSource.CLOUD_SEED -> MaterialTheme.colorScheme.onSecondaryContainer
        PersonReferenceSource.MANUAL -> MaterialTheme.colorScheme.onPrimaryContainer
        PersonReferenceSource.AUTO -> Color.White
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        val localAvatar = item.avatarPath?.takeIf { it.isNotBlank() }
        val cloudUrl = item.cloudCropUrl?.takeIf { it.isNotBlank() }
        val cloudId = item.cloudCropId?.takeIf { it.isNotBlank() }
        when {
            localAvatar != null -> {
                val avFile = java.io.File(localAvatar)
                val cacheKey = "ref_av_${item.faceId}_${avFile.lastModified()}"
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(avFile)
                        .memoryCacheKey(cacheKey)
                        .diskCacheKey(cacheKey)
                        .build(),
                    imageLoader = imageLoader,
                    contentDescription = badgeText,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            cloudUrl != null -> {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(cloudUrl)
                        .apply {
                            if (cloudId != null) {
                                memoryCacheKey("facecrop_$cloudId")
                                diskCacheKey("facecrop_$cloudId")
                            }
                        }
                        .build(),
                    imageLoader = imageLoader,
                    contentDescription = badgeText,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            fallbackPhoto != null -> {
                PhotoGridItem(
                    photo = fallbackPhoto,
                    imageLoader = imageLoader,
                    onClick = {}
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(5.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(enabled = enabled, onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.photos_person_action_remove_reference),
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
        }

        Surface(
            shape = RoundedCornerShape(6.dp),
            color = badgeBg,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(5.dp)
        ) {
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall,
                color = badgeFg,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun PersonReferencePhotoPickerSheet(
    personPhotos: List<PhotoAssetEntity>,
    libraryPhotos: List<PhotoAssetEntity>,
    existingRefAssetIds: Set<String>,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    var tabIndex by remember { mutableStateOf(if (personPhotos.isNotEmpty()) 0 else 1) }
    val activePhotos = if (tabIndex == 0) personPhotos else libraryPhotos
    val chosen = remember { mutableStateListOf<String>() }

    AppBottomSheet(
        show = true,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.photos_person_ref_picker_title)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            val pickerCols = (maxWidth.value / 130f).toInt().coerceIn(3, 7)
            val chunks = remember(activePhotos, pickerCols) { activePhotos.chunked(pickerCols) }

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (tabIndex == 0) {
                        AppPrimaryButton(onClick = { tabIndex = 0 }) {
                            Text(stringResource(R.string.photos_person_ref_picker_tab_person))
                        }
                        AppSecondaryButton(onClick = { tabIndex = 1 }) {
                            Text(stringResource(R.string.photos_person_ref_picker_tab_all))
                        }
                    } else {
                        AppSecondaryButton(onClick = { tabIndex = 0 }) {
                            Text(stringResource(R.string.photos_person_ref_picker_tab_person))
                        }
                        AppPrimaryButton(onClick = { tabIndex = 1 }) {
                            Text(stringResource(R.string.photos_person_ref_picker_tab_all))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    AppPrimaryButton(
                        enabled = chosen.isNotEmpty(),
                        onClick = { onConfirm(chosen.toList()) }
                    ) {
                        Text("${stringResource(R.string.photos_action_confirm)} (${chosen.size})")
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(400.dp),
                    contentPadding = PaddingValues(2.dp)
                ) {
                    items(
                        items = chunks,
                        key = { row -> "${tabIndex}_${row.joinToString("_") { it.id }}" }
                    ) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            for (photo in row) {
                                val alreadyManualRef = existingRefAssetIds.contains(photo.id)
                                val isPicked = chosen.contains(photo.id)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                ) {
                                    PhotoGridItem(
                                        photo = photo,
                                        imageLoader = imageLoader,
                                        onClick = {
                                            if (!alreadyManualRef) {
                                                if (isPicked) chosen.remove(photo.id) else chosen.add(photo.id)
                                            }
                                        }
                                    )
                                    if (alreadyManualRef || isPicked) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (alreadyManualRef) Color.Gray.copy(alpha = 0.7f)
                                                    else MaterialTheme.colorScheme.primary
                                                )
                                                .border(1.5.dp, Color.White, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            repeat(pickerCols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonCoverPhotoPickerSheet(
    personPhotos: List<PhotoAssetEntity>,
    libraryPhotos: List<PhotoAssetEntity>,
    canResetToDefault: Boolean,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onSelectPhoto: (String) -> Unit,
    onResetToDefault: () -> Unit
) {
    var tabIndex by remember { mutableStateOf(if (personPhotos.isNotEmpty()) 0 else 1) }
    val activePhotos = if (tabIndex == 0) personPhotos else libraryPhotos

    AppBottomSheet(
        show = true,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.photos_person_cover_picker_title)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            val pickerCols = (maxWidth.value / 130f).toInt().coerceIn(3, 7)
            val chunks = remember(activePhotos, pickerCols) { activePhotos.chunked(pickerCols) }

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (tabIndex == 0) {
                        AppPrimaryButton(onClick = { tabIndex = 0 }) {
                            Text(stringResource(R.string.photos_person_ref_picker_tab_person))
                        }
                        AppSecondaryButton(onClick = { tabIndex = 1 }) {
                            Text(stringResource(R.string.photos_person_ref_picker_tab_all))
                        }
                    } else {
                        AppSecondaryButton(onClick = { tabIndex = 0 }) {
                            Text(stringResource(R.string.photos_person_ref_picker_tab_person))
                        }
                        AppPrimaryButton(onClick = { tabIndex = 1 }) {
                            Text(stringResource(R.string.photos_person_ref_picker_tab_all))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (canResetToDefault) {
                        AppTextActionButton(
                            text = stringResource(R.string.photos_person_cover_reset),
                            onClick = onResetToDefault
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(400.dp),
                    contentPadding = PaddingValues(2.dp)
                ) {
                    items(
                        items = chunks,
                        key = { row -> "cover_${tabIndex}_${row.joinToString("_") { it.id }}" }
                    ) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp),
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
                                        onClick = { onSelectPhoto(photo.id) }
                                    )
                                }
                            }
                            repeat(pickerCols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PersonTargetPickerSheet(
    show: Boolean,
    title: String,
    candidates: List<PersonWithStats>,
    unnamedPeople: List<PersonWithStats>,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val context = LocalContext.current
    AppBottomSheet(
        show = show,
        onDismissRequest = onDismiss,
        title = title
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(items = candidates, key = { it.person.id }) { entry ->
                val p = entry.person
                val rawName = p.displayName.ifBlank { p.fullName }
                val label = if (rawName.isNotBlank()) {
                    rawName
                } else {
                    val idx = unnamedPeople.indexOfFirst { it.person.id == p.id }.coerceAtLeast(0) + 1
                    if (p.detectionType >= 2) {
                        stringResource(R.string.photos_people_unnamed_pet_name, idx)
                    } else {
                        stringResource(R.string.photos_people_unnamed_name, idx)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(p.id) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(label.take(1), fontWeight = FontWeight.Bold)
                        val localPath = p.localAvatarPath?.takeIf { it.isNotBlank() && java.io.File(it).exists() }
                        val cropUrl = p.faceCropUrl
                        val cropId = p.faceCropId
                        if (localPath != null) {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(java.io.File(localPath)).build(),
                                imageLoader = imageLoader,
                                contentDescription = label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (!cropUrl.isNullOrBlank() && !cropId.isNullOrBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(cropUrl)
                                    .memoryCacheKey("facecrop_$cropId")
                                    .diskCacheKey("facecrop_$cropId")
                                    .build(),
                                imageLoader = imageLoader,
                                contentDescription = label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.photos_album_count, entry.photoCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AppGroupDivider()
            }
        }
    }
}

@Composable
internal fun AlbumPickerSheet(
    show: Boolean,
    albumsWithStats: List<AlbumWithStats>,
    isMutating: Boolean,
    onDismiss: () -> Unit,
    onSelectAlbum: (String) -> Unit
) {
    val userAlbums = remember(albumsWithStats) {
        albumsWithStats.filter {
            it.album.albumType == 0 && !it.album.id.startsWith(PhotoCollectionsRepo.SMART_ALBUM_PREFIX)
        }
    }
    AppBottomSheet(
        show = show,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.photos_pick_album_title)
    ) {
        if (userAlbums.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.photos_albums_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(items = userAlbums, key = { it.album.id }) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isMutating) { onSelectAlbum(entry.album.id) }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Collections,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = entry.album.name,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.photos_album_count, entry.itemCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AppGroupDivider()
                }
            }
        }
    }
}

@Composable
private fun PhotoMultiPickerSheet(
    libraryPhotos: List<PhotoAssetEntity>,
    existingIds: Set<String>,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    val chosen = remember { mutableStateListOf<String>() }

    AppBottomSheet(
        show = true,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.photos_picker_title)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            val pickerCols = (maxWidth.value / 130f).toInt().coerceIn(3, 7)
            val chunks = remember(libraryPhotos, pickerCols) { libraryPhotos.chunked(pickerCols) }

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.photos_selected_count, chosen.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AppPrimaryButton(
                        enabled = chosen.isNotEmpty(),
                        onClick = { onConfirm(chosen.toList()) }
                    ) {
                        Text(stringResource(R.string.photos_action_confirm))
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp),
                    contentPadding = PaddingValues(2.dp)
                ) {
                    items(
                        items = chunks,
                        key = { row -> row.joinToString("_") { it.id } }
                    ) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            for (photo in row) {
                                val alreadyIn = existingIds.contains(photo.id)
                                val isPicked = chosen.contains(photo.id)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                ) {
                                    PhotoGridItem(
                                        photo = photo,
                                        imageLoader = imageLoader,
                                        onClick = {
                                            if (!alreadyIn) {
                                                if (isPicked) chosen.remove(photo.id) else chosen.add(photo.id)
                                            }
                                        }
                                    )
                                    if (alreadyIn || isPicked) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (alreadyIn) Color.Gray.copy(alpha = 0.7f)
                                                    else MaterialTheme.colorScheme.primary
                                                )
                                                .border(1.5.dp, Color.White, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            repeat(pickerCols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

private fun silenceWebViewMedia(wv: WebView?) {
    wv ?: return
    runCatching {
        wv.evaluateJavascript(
            "try{document.querySelectorAll('video,audio').forEach(function(m){m.pause();m.muted=true;m.removeAttribute('src');m.load();});}catch(e){}",
            null
        )
    }
    runCatching {
        wv.stopLoading()
        wv.onPause()
        wv.loadUrl("about:blank")
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MemoryWebPlayerOverlay(
    url: String,
    title: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val appSettings = remember(context) { context.appContainer().appSettings }
    val hintDismissed by appSettings.memoryWebHintDismissed.collectAsStateWithLifecycle()
    var isFullscreen by rememberSaveable(url) { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    val dismissAndStop = {
        silenceWebViewMedia(webViewRef)
        onDismiss()
    }

    HideSystemBars(immersive = isFullscreen)

    DisposableEffect(view) {
        val activity = view.context as? Activity
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        val previousLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (previousLightNav != null) {
                controller.isAppearanceLightNavigationBars = previousLightNav
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching { webViewRef?.onPause() }
                Lifecycle.Event.ON_RESUME -> runCatching { webViewRef?.onResume() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            silenceWebViewMedia(webViewRef)
        }
    }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var isClosing by remember { mutableStateOf(false) }
    var closingFromGesture by remember { mutableStateOf(false) }
    var closeCommitStartProgress by remember { mutableStateOf(0f) }
    val exitProgress = remember { Animatable(0f) }
    var closeGestureProgress by remember { mutableStateOf<Float?>(null) }
    var closeGestureEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var backAnimJob by remember { mutableStateOf<Job?>(null) }

    fun dismissWithAnimation(fromGestureProgress: Float? = null) {
        if (isClosing) return
        silenceWebViewMedia(webViewRef)
        isClosing = true
        closingFromGesture = fromGestureProgress != null && fromGestureProgress > 0.001f
        closeCommitStartProgress = (fromGestureProgress ?: 0f).coerceIn(0f, 1f)
        closeGestureProgress = null
        backAnimJob?.cancel()
        backAnimJob = scope.launch {
            exitProgress.snapTo(0f)
            exitProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (closingFromGesture) 170 else 155,
                    easing = FastOutLinearInEasing
                )
            )
            onDismiss()
        }
    }

    PredictiveBackHandler(enabled = !isClosing) { flow ->
        val wv = webViewRef
        val willClose = !isFullscreen && (
            wv == null || !wv.canGoBack() ||
                wv.url.orEmpty().let { it.startsWith("about:blank") || it.contains("/#/memories/") }
            )
        var lastProgress = 0f
        try {
            flow.collect { backEvent ->
                lastProgress = backEvent.progress.coerceIn(0f, 1f)
                if (willClose) {
                    closeGestureEdge = backEvent.swipeEdge
                    closeGestureProgress = lastProgress
                }
            }
            if (isFullscreen) {
                isFullscreen = false
            } else if (!willClose && wv != null && wv.canGoBack()) {
                wv.goBack()
            } else {
                dismissWithAnimation(lastProgress)
            }
        } catch (e: CancellationException) {
            if (willClose) {
                val from = closeGestureProgress ?: lastProgress
                backAnimJob?.cancel()
                backAnimJob = scope.launch {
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

    val exitSlidePx = with(density) { 72.dp.toPx() }
    val gestureShiftPx = with(density) { 28.dp.toPx() }
    val maxCornerPx = with(density) { 28.dp.toPx() }
    val enterCornerPx = with(density) { 20.dp.toPx() }
    val gestureP = closeGestureProgress?.coerceIn(0f, 1f)
    val exitT = exitProgress.value.coerceIn(0f, 1f)
    val edgeSign = if (closeGestureEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f

    Box(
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
                        clip = true
                        shape = RoundedCornerShape(startCorner.coerceAtLeast(enterCornerPx))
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
                    }
                    gestureP != null -> {
                        val s = lerp(1f, 0.88f, gestureP)
                        scaleX = s
                        scaleY = s
                        translationX = edgeSign * gestureP * gestureShiftPx
                        val corner = lerp(0f, maxCornerPx, gestureP)
                        clip = corner > 0.5f
                        if (clip) shape = RoundedCornerShape(corner)
                    }
                }
            }
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = !isFullscreen,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AppSmallTopBar(
                        title = title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.photos_subtab_memories),
                        navigationIcon = {
                            AppIconButton(onClick = { dismissWithAnimation() }) {
                                Icon(
                                    imageVector = AppIcons.close(),
                                    contentDescription = stringResource(R.string.photos_back_cd)
                                )
                            }
                        },
                        actions = {
                            AppIconButton(
                                onClick = { webViewRef?.reload() },
                                tooltip = stringResource(R.string.photos_refresh_cd)
                            ) {
                                Icon(
                                    imageVector = AppIcons.refresh(),
                                    contentDescription = stringResource(R.string.photos_refresh_cd)
                                )
                            }
                            AppIconButton(
                                onClick = { isFullscreen = true },
                                tooltip = stringResource(R.string.photos_memory_fullscreen_cd)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Fullscreen,
                                    contentDescription = stringResource(R.string.photos_memory_fullscreen_cd)
                                )
                            }
                        }
                    )
                    AnimatedVisibility(visible = !hintDismissed) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.photos_memory_web_hint),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                AppIconButton(onClick = { appSettings.dismissMemoryWebHint() }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.photos_memory_hint_dismiss_cd),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val webInsetsModifier = if (isFullscreen) {
                Modifier
            } else {
                Modifier
                    .navigationBarsPadding()
                    .windowInsetsPadding(
                        WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                    )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black)
                    .then(webInsetsModifier)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val sessionManager = ctx.appContainer().sessionManager
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setBackgroundColor(android.graphics.Color.BLACK)
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                mediaPlaybackRequiresUserGesture = false
                                applyHardenedICloudDefaults()
                                userAgentString =
                                    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
                            }
                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    return handleICloudShouldOverrideUrlLoading(ctx, request?.url)
                                }

                                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                    super.onPageFinished(view, loadedUrl)
                                    Log.d("MemoryWebPlayer", "onPageFinished host=${AppleUrlPolicy.safeUrlHost(loadedUrl)}")
                                    sessionManager.trySyncFreshCookiesFromWeb()
                                }

                                override fun doUpdateVisitedHistory(view: WebView?, visitedUrl: String?, isReload: Boolean) {
                                    super.doUpdateVisitedHistory(view, visitedUrl, isReload)
                                    Log.d("MemoryWebPlayer", "visitedUrl host=${AppleUrlPolicy.safeUrlHost(visitedUrl)}")
                                }
                            }
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)
                            val host = if (sessionManager.isChinaMainland()) "https://www.icloud.com.cn" else "https://www.icloud.com"
                            val domain = if (sessionManager.isChinaMainland()) ".icloud.com.cn" else ".icloud.com"
                            sessionManager.getCookieString()?.split(';')?.forEach { pair ->
                                val trimmed = pair.trim()
                                if (trimmed.contains("=")) {
                                    val k = trimmed.substringBefore('=').trim()
                                    val v = trimmed.substringAfter('=').trim()
                                    if (k.isNotEmpty() && !k.startsWith("$")) {
                                        cm.setCookie(host, "$k=$v; Domain=$domain; Path=/; Secure")
                                    }
                                }
                            }
                            cm.flush()
                            if (isTrustedInitialICloudWebUrl(url)) {
                                loadUrl(url)
                            }
                            webViewRef = this
                        }
                    },
                    update = { wv ->
                        if (isTrustedInitialICloudWebUrl(url) && wv.url != url && wv.originalUrl != url) {
                            wv.loadUrl(url)
                        }
                    },
                    onRelease = { wv ->
                        silenceWebViewMedia(wv)
                        runCatching {
                            wv.clearHistory()
                            wv.removeAllViews()
                            wv.destroy()
                        }
                        if (webViewRef === wv) {
                            webViewRef = null
                        }
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = isFullscreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(
                    WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.End)
                )
                .padding(top = 14.dp, end = 14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.56f),
                modifier = Modifier
                    .size(40.dp)
                    .clickable { isFullscreen = false }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.FullscreenExit,
                        contentDescription = stringResource(R.string.photos_memory_exit_fullscreen_cd),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

internal fun smartTitleRes(type: SmartAlbumType): Int = when (type) {
    SmartAlbumType.FAVORITE -> R.string.photos_smart_favorite
    SmartAlbumType.VIDEO -> R.string.photos_smart_video
    SmartAlbumType.LIVE -> R.string.photos_smart_live
    SmartAlbumType.DEPTH -> R.string.photos_smart_portrait
    SmartAlbumType.SCREENSHOT -> R.string.photos_smart_screenshot
    SmartAlbumType.SELFIE -> R.string.photos_smart_selfie
    SmartAlbumType.PANORAMA -> R.string.photos_smart_panorama
    SmartAlbumType.SLOMO -> R.string.photos_smart_slomo
    SmartAlbumType.TIMELAPSE -> R.string.photos_smart_timelapse
    SmartAlbumType.ANIMATED -> R.string.photos_smart_animated
    SmartAlbumType.HIDDEN -> R.string.photos_smart_hidden
}
