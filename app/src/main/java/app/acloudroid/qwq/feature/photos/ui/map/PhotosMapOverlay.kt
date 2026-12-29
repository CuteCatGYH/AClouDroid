package app.acloudroid.qwq.feature.photos.ui.map

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TonalToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.data.settings.MapTileProviderPreference
import app.acloudroid.qwq.data.settings.ResolvedMapProvider
import app.acloudroid.qwq.data.settings.resolveMapProvider
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.ui.design.AppIcons
import app.acloudroid.qwq.ui.theme.LocalUiStyle
import app.acloudroid.qwq.ui.theme.Material1Tokens
import app.acloudroid.qwq.ui.theme.OneUITokens
import app.acloudroid.qwq.ui.theme.UiStyle
import top.yukonga.miuix.kmp.theme.MiuixTheme
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoGeoPointRow
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageModel
import app.acloudroid.qwq.feature.photos.ui.PhotoGridItem
import app.acloudroid.qwq.feature.photos.ui.ThumbnailBoundsTracker
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt

private enum class MapViewMode {
    MAP,
    SATELLITE,
    GRID
}

private data class MapPlaceSuggestion(
    val label: String,
    val count: Int,
    val photos: List<PhotoGeoPointRow>,
    val isAggregateMatch: Boolean = false
)

/**
 * Full-screen Apple Photos-inspired interactive Photo Map overlay.
 *
 * Features:
 *  - Native Compose Web-Mercator tile rendering with ancestor fallback (no white flashes on zoom)
 *  - Standard (AMap / Carto Dark), Satellite + Chinese labels (AMap), and Viewport Grid modes
 *  - Real-time O(N) screen-grid photo clustering with white-bordered pointed thumbnail pins
 *  - Instant offline place search with smooth camera fly-to framing
 *  - Bottom/side cluster drawer with full photo grid + seamless handoff to native PhotoViewer
 */
@Composable
internal fun PhotosMapOverlay(
    geoPhotos: List<PhotoGeoPointRow>,
    isChildOverlayOpen: Boolean,
    imageLoader: ImageLoader,
    thumbnailBounds: ThumbnailBoundsTracker,
    rootCoords: LayoutCoordinates?,
    bottomInset: Dp = 0.dp,
    providerPreference: MapTileProviderPreference = MapTileProviderPreference.AUTO,
    isChinaMainlandAccount: Boolean = true,
    onSelectProvider: (MapTileProviderPreference) -> Unit = {},
    focusLatitude: Double? = null,
    focusLongitude: Double? = null,
    focusZoom: Double = 15.0,
    focusRequestId: Long = 0L,
    onResolvePhotosByIds: suspend (List<String>) -> List<PhotoAssetEntity>,
    onOpenPhoto: (PhotoAssetEntity, List<PhotoAssetEntity>) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val currentLocale = LocalConfiguration.current.locales.get(0) ?: Locale.getDefault()
    val chinaMainlandPhotoRatio = remember(geoPhotos) {
        if (geoPhotos.size < app.acloudroid.qwq.data.settings.MIN_GEO_PHOTOS_FOR_AUTO_MAP) {
            null
        } else {
            val cnCount = geoPhotos.count { GeoCoordinateTransform.isInChinaMainland(it.latitude, it.longitude) }
            cnCount.toFloat() / geoPhotos.size.toFloat()
        }
    }
    val resolvedProvider = remember(providerPreference, isChinaMainlandAccount, currentLocale, chinaMainlandPhotoRatio) {
        resolveMapProvider(providerPreference, isChinaMainlandAccount, currentLocale, chinaMainlandPhotoRatio)
    }
    val usesGcj02 = resolvedProvider.usesGcj02

    val systemDark = isSystemInDarkTheme()
    var viewMode by remember { mutableStateOf(MapViewMode.MAP) }
    var lastMapMode by remember { mutableStateOf(MapViewMode.MAP) }
    var useDarkVectorMap by remember { mutableStateOf(systemDark) }
    var showProviderPicker by remember { mutableStateOf(false) }

    val activeStyle = remember(viewMode, lastMapMode, useDarkVectorMap) {
        val effectiveMapMode = if (viewMode == MapViewMode.GRID) lastMapMode else viewMode
        when (effectiveMapMode) {
            MapViewMode.SATELLITE -> MapBaseStyle.SATELLITE
            MapViewMode.MAP, MapViewMode.GRID ->
                if (useDarkVectorMap) MapBaseStyle.DARK else MapBaseStyle.STANDARD
        }
    }

    // Camera state in the active provider's coordinate space (GCJ-02 for AMap, WGS-84 for OSM/OpenTopoMap/EOX).
    var centerLat by remember { mutableDoubleStateOf(35.86) }
    var centerLon by remember { mutableDoubleStateOf(104.19) }
    var zoom by remember { mutableDoubleStateOf(4.2) }
    var hasFittedInitial by remember { mutableStateOf(false) }
    var lastCameraUsesGcj02 by remember { mutableStateOf(usesGcj02) }

    // Keep the viewport locked on the same real-world spot when switching GCJ-02 <-> WGS-84 providers.
    LaunchedEffect(usesGcj02) {
        if (hasFittedInitial && lastCameraUsesGcj02 != usesGcj02) {
            val (nextLat, nextLon) = if (usesGcj02) {
                GeoCoordinateTransform.wgs84ToGcj02(centerLat, centerLon)
            } else {
                GeoCoordinateTransform.gcj02ToWgs84(centerLat, centerLon)
            }
            centerLat = nextLat
            centerLon = nextLon
        }
        lastCameraUsesGcj02 = usesGcj02
    }

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var tileVersion by remember { mutableIntStateOf(0) }

    // Interactive overlays inside the map screen
    var searchExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCluster by remember { mutableStateOf<PhotoMapCluster?>(null) }
    var selectedClusterPhotos by remember { mutableStateOf<List<PhotoAssetEntity>>(emptyList()) }
    var viewportGridPhotos by remember { mutableStateOf<List<PhotoAssetEntity>>(emptyList()) }

    val tileLoader = remember(context) {
        PhotoMapTileLoader(context) {
            scope.launch { tileVersion++ }
        }
    }
    DisposableEffect(tileLoader) {
        onDispose { tileLoader.close() }
    }

    var cameraAnimJob by remember { mutableStateOf<Job?>(null) }

    fun animateCameraTo(targetLat: Double, targetLon: Double, targetZoom: Double) {
        cameraAnimJob?.cancel()
        val startLat = centerLat
        val startLon = centerLon
        val startZoom = zoom
        val clampedLat = WebMercatorProjection.clampLat(targetLat)
        val wrappedLon = WebMercatorProjection.wrapLon(targetLon)
        val clampedZoom = targetZoom.coerceIn(WebMercatorProjection.MIN_ZOOM, WebMercatorProjection.MAX_ZOOM)
        var dLon = wrappedLon - startLon
        if (dLon > 180.0) dLon -= 360.0
        if (dLon < -180.0) dLon += 360.0

        cameraAnimJob = scope.launch {
            val anim = Animatable(0f)
            anim.animateTo(1f, tween(durationMillis = 360, easing = FastOutSlowInEasing)) {
                val t = value.toDouble()
                centerLat = WebMercatorProjection.clampLat(startLat + (clampedLat - startLat) * t)
                centerLon = WebMercatorProjection.wrapLon(startLon + dLon * t)
                zoom = startZoom + (clampedZoom - startZoom) * t
            }
        }
    }

    val tileSizePx = with(density) { 256.dp.toPx().toDouble() }
    val clusterCellPx = with(density) { 68.dp.toPx() }

    fun fitPhotos(
        targetPhotos: List<PhotoGeoPointRow>,
        animate: Boolean,
        trimOutliers: Boolean = false
    ) {
        if (targetPhotos.isEmpty() || viewportSize.width <= 0 || viewportSize.height <= 0) return
        val useGcj = usesGcj02
        val lats = DoubleArray(targetPhotos.size)
        val lons = DoubleArray(targetPhotos.size)
        for (i in targetPhotos.indices) {
            val p = targetPhotos[i]
            if (useGcj) {
                val (glat, glon) = GeoCoordinateTransform.wgs84ToGcj02(p.latitude, p.longitude)
                lats[i] = glat
                lons[i] = glon
            } else {
                lats[i] = p.latitude
                lons[i] = p.longitude
            }
        }
        val (tLat, tLon, tZoom) = WebMercatorProjection.fitBounds(
            lats = lats,
            lons = lons,
            viewportWidthPx = viewportSize.width.toFloat(),
            viewportHeightPx = viewportSize.height.toFloat(),
            tileSizePx = tileSizePx,
            trimOutliers = trimOutliers
        )
        if (animate) {
            animateCameraTo(tLat, tLon, tZoom)
        } else {
            centerLat = tLat
            centerLon = tLon
            zoom = tZoom
        }
    }

    // Focus directly on a specific photo coordinate when opened from PhotoInfoCard,
    // or auto-frame all geotagged photos on normal map entry.
    var lastHandledFocusRequestId by remember { mutableStateOf(0L) }
    LaunchedEffect(focusRequestId, focusLatitude, focusLongitude, viewportSize) {
        if (focusLatitude != null && focusLongitude != null && focusRequestId != 0L && focusRequestId != lastHandledFocusRequestId) {
            val (dispLat, dispLon) = if (usesGcj02) {
                GeoCoordinateTransform.wgs84ToGcj02(focusLatitude, focusLongitude)
            } else {
                focusLatitude to focusLongitude
            }
            selectedCluster = null
            searchExpanded = false
            if (viewMode == MapViewMode.GRID) viewMode = lastMapMode
            if (!hasFittedInitial) {
                centerLat = dispLat
                centerLon = dispLon
                zoom = focusZoom.coerceIn(WebMercatorProjection.MIN_ZOOM, WebMercatorProjection.MAX_ZOOM)
                hasFittedInitial = true
            } else {
                animateCameraTo(dispLat, dispLon, focusZoom)
            }
            lastHandledFocusRequestId = focusRequestId
        }
    }

    LaunchedEffect(geoPhotos.size, viewportSize, focusRequestId) {
        if (!hasFittedInitial && focusLatitude == null && geoPhotos.isNotEmpty() && viewportSize.width > 0 && viewportSize.height > 0) {
            fitPhotos(geoPhotos, animate = false, trimOutliers = true)
            hasFittedInitial = true
        }
    }

    // World-space cluster cache keyed by 0.5-zoom steps (clusterLevel = round(zoom * 2)).
    // Panning NEVER changes clusterLevel so pins stay 100% glued to the map; zooming splits/merges
    // at Apple Photos-like density with ±0.12 hysteresis to prevent threshold flicker.
    val worldClusterCache = remember(geoPhotos, usesGcj02, tileSizePx, clusterCellPx) {
        HashMap<Int, List<WorldPhotoCluster>>()
    }
    var activeClusterLevel by remember {
        mutableIntStateOf(round(zoom * 2.0).toInt().coerceIn(2, 36))
    }
    val activeClusterZoom = activeClusterLevel * 0.5
    val targetClusterLevel = when {
        zoom >= activeClusterZoom + 0.37 -> round(zoom * 2.0).toInt().coerceIn(2, 36)
        zoom <= activeClusterZoom - 0.37 -> round(zoom * 2.0).toInt().coerceIn(2, 36)
        else -> activeClusterLevel
    }
    if (targetClusterLevel != activeClusterLevel) {
        activeClusterLevel = targetClusterLevel
    }

    val worldClusters = remember(
        geoPhotos,
        usesGcj02,
        tileSizePx,
        clusterCellPx,
        activeClusterLevel
    ) {
        worldClusterCache.getOrPut(activeClusterLevel) {
            PhotoMapClusterer.buildWorldClusters(
                photos = geoPhotos,
                clusterZoom = activeClusterLevel * 0.5,
                tileSizePx = tileSizePx,
                cellSizePx = clusterCellPx,
                useGcj02 = usesGcj02
            )
        }
    }

    // Synchronously compute zoom-transition diffs on the exact frame worldClusters changes so
    // newly split pins start at alpha=0 (smooth pop-in) and merged/absorbed pins start fading out
    // on the same frame with zero 1-frame blink.
    val transitionTracker = remember(geoPhotos, usesGcj02) {
        object {
            var level: Int = activeClusterLevel
            var clusters: List<WorldPhotoCluster> = emptyList()
            var bornIds: Set<String> = emptySet()
            var exiting: List<WorldPhotoCluster> = emptyList()
            var exitGen: Int = 0
        }
    }
    if (transitionTracker.clusters !== worldClusters) {
        if (transitionTracker.clusters.isNotEmpty() && transitionTracker.level != activeClusterLevel) {
            val prevIds = transitionTracker.clusters.mapTo(HashSet(transitionTracker.clusters.size)) { it.id }
            val currIds = worldClusters.mapTo(HashSet(worldClusters.size)) { it.id }
            transitionTracker.bornIds = currIds - prevIds
            val dying = transitionTracker.clusters.filter { it.id !in currIds }
            if (dying.isNotEmpty()) {
                transitionTracker.exiting = dying
                transitionTracker.exitGen++
            }
        } else if (transitionTracker.clusters.isEmpty()) {
            transitionTracker.bornIds = emptySet()
            transitionTracker.exiting = emptyList()
        }
        transitionTracker.clusters = worldClusters
        transitionTracker.level = activeClusterLevel
    }

    val currentExitGen = transitionTracker.exitGen
    var clearedExitGen by remember(geoPhotos, usesGcj02) { mutableIntStateOf(0) }
    LaunchedEffect(currentExitGen) {
        if (currentExitGen > clearedExitGen) {
            delay(175L)
            clearedExitGen = currentExitGen
        }
    }
    val newlyBornPinIds = transitionTracker.bornIds
    val exitingWorldClusters = if (clearedExitGen < currentExitGen) transitionTracker.exiting else emptyList()

    // Fast O(K) screen projection of cached world clusters on every pan/zoom frame.
    val visibleClusters = remember(
        worldClusters,
        centerLat,
        centerLon,
        zoom,
        viewportSize,
        tileSizePx,
        clusterCellPx
    ) {
        PhotoMapClusterer.projectVisibleClusters(
            worldClusters = worldClusters,
            centerLat = centerLat,
            centerLon = centerLon,
            zoom = zoom,
            viewportWidthPx = viewportSize.width.toFloat(),
            viewportHeightPx = viewportSize.height.toFloat(),
            tileSizePx = tileSizePx,
            marginPx = clusterCellPx * 1.4f
        )
    }

    val visibleExitingClusters = remember(
        exitingWorldClusters,
        centerLat,
        centerLon,
        zoom,
        viewportSize,
        tileSizePx,
        clusterCellPx
    ) {
        if (exitingWorldClusters.isEmpty()) {
            emptyList()
        } else {
            PhotoMapClusterer.projectVisibleClusters(
                worldClusters = exitingWorldClusters,
                centerLat = centerLat,
                centerLon = centerLon,
                zoom = zoom,
                viewportWidthPx = viewportSize.width.toFloat(),
                viewportHeightPx = viewportSize.height.toFloat(),
                tileSizePx = tileSizePx,
                marginPx = clusterCellPx
            )
        }
    }

    // Resolve full PhotoAssetEntity list when a cluster sheet opens.
    LaunchedEffect(selectedCluster?.id, selectedCluster?.count) {
        val c = selectedCluster
        if (c == null) {
            selectedClusterPhotos = emptyList()
        } else {
            val resolved = onResolvePhotosByIds(c.photoIds)
            selectedClusterPhotos = resolved.sortedByDescending { it.assetDate }
        }
    }

    // Resolve full PhotoAssetEntity list for "Grid" mode (all photos in current viewport).
    LaunchedEffect(viewMode, geoPhotos, centerLat, centerLon, zoom, viewportSize, usesGcj02) {
        if (viewMode == MapViewMode.GRID) {
            val ids = PhotoMapClusterer.findVisiblePhotoIds(
                photos = geoPhotos,
                centerLat = centerLat,
                centerLon = centerLon,
                zoom = zoom,
                viewportWidthPx = viewportSize.width.toFloat(),
                viewportHeightPx = viewportSize.height.toFloat(),
                tileSizePx = tileSizePx,
                useGcj02 = usesGcj02
            )
            val resolved = onResolvePhotosByIds(ids)
            viewportGridPhotos = resolved.sortedByDescending { it.assetDate }
        }
    }

    // Pre-grouped place suggestions for instant offline place search.
    val placeGroups = remember(geoPhotos) {
        geoPhotos
            .filter { !it.locationName.isNullOrBlank() }
            .groupBy { it.locationName!! }
            .entries
            .sortedByDescending { it.value.size }
            .map { (name, items) -> MapPlaceSuggestion(label = name, count = items.size, photos = items) }
    }

    val filteredSuggestions = remember(searchQuery, placeGroups, geoPhotos) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            placeGroups.take(12)
        } else {
            val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val matchingPhotos = geoPhotos.filter { p ->
                val text = p.locationSearchText ?: p.locationName ?: return@filter false
                tokens.all { tok -> text.contains(tok, ignoreCase = true) }
            }
            val subGroups = matchingPhotos
                .filter { !it.locationName.isNullOrBlank() }
                .groupBy { it.locationName!! }
                .entries
                .sortedByDescending { it.value.size }
                .take(15)
                .map { (name, items) -> MapPlaceSuggestion(label = name, count = items.size, photos = items) }

            buildList {
                if (matchingPhotos.isNotEmpty() && subGroups.size > 1) {
                    add(
                        MapPlaceSuggestion(
                            label = q,
                            count = matchingPhotos.size,
                            photos = matchingPhotos,
                            isAggregateMatch = true
                        )
                    )
                }
                addAll(subGroups)
            }
        }
    }

    // Enter / predictive-back / commit-exit animation states (aligned with PhotosSearchOverlay)
    val enterProgress = remember { Animatable(0f) }
    var isClosing by remember { mutableStateOf(false) }
    var closingFromGesture by remember { mutableStateOf(false) }
    var closeCommitStartProgress by remember { mutableStateOf(0f) }
    val exitProgress = remember { Animatable(0f) }
    var closeGestureProgress by remember { mutableStateOf<Float?>(null) }
    var closeGestureEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    var backAnimJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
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
        keyboard?.hide()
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
            onClose()
        }
    }

    // Predictive back gesture handling inside the map overlay.
    PredictiveBackHandler(enabled = !isChildOverlayOpen && !isClosing) { flow ->
        val closingOverlay = !showProviderPicker && !searchExpanded && selectedCluster == null && viewMode != MapViewMode.GRID
        var lastProgress = 0f
        try {
            flow.collect { backEvent ->
                lastProgress = backEvent.progress.coerceIn(0f, 1f)
                if (closingOverlay) {
                    closeGestureEdge = backEvent.swipeEdge
                    closeGestureProgress = lastProgress
                }
            }
            when {
                showProviderPicker -> showProviderPicker = false
                searchExpanded -> {
                    searchExpanded = false
                    searchQuery = ""
                    keyboard?.hide()
                }
                selectedCluster != null -> selectedCluster = null
                viewMode == MapViewMode.GRID -> viewMode = lastMapMode
                else -> closeWithAnimation(lastProgress)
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

    val uiStyle = LocalUiStyle.current
    val isMiuix = uiStyle == UiStyle.MIUIX
    val isOneUi = uiStyle == UiStyle.ONE_UI
    val isMaterial1 = uiStyle == UiStyle.MATERIAL1
    val isAppDark = if (isMiuix) {
        MiuixTheme.colorScheme.surface.luminance() < 0.5f
    } else {
        MaterialTheme.colorScheme.surface.luminance() < 0.5f
    }
    val isDarkChrome = viewMode == MapViewMode.SATELLITE || (viewMode == MapViewMode.MAP && useDarkVectorMap)
    val topBarDarkChrome = if (viewMode == MapViewMode.GRID) isAppDark else isDarkChrome
    val mapChrome = rememberMapChromeTokens(uiStyle = uiStyle, isDarkChrome = isDarkChrome)
    val topBarChrome = rememberMapChromeTokens(uiStyle = uiStyle, isDarkChrome = topBarDarkChrome)
    val mapBackground = when (activeStyle) {
        MapBaseStyle.SATELLITE -> Color(0xFF0A192F)
        MapBaseStyle.DARK -> Color(0xFF14181F)
        MapBaseStyle.STANDARD -> Color(0xFFE9EEF2)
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
                .background(if (viewMode == MapViewMode.GRID) MaterialTheme.colorScheme.background else mapBackground)
                .onSizeChanged { viewportSize = it }
        ) {
        if (viewMode != MapViewMode.GRID) {
            val pinWidthPx = with(density) { 60.dp.toPx() }
            val pinHeightPx = with(density) { 68.dp.toPx() }
            val pinHitPadPx = with(density) { 4.dp.toPx() }
            val latestVisibleClusters by rememberUpdatedState(visibleClusters)
            val latestViewportSize by rememberUpdatedState(viewportSize)

            // 1. Interactive Web-Mercator tile canvas + unified gesture layer (pins never block pinch-zoom)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, pan, zoomChange, _ ->
                            cameraAnimJob?.cancel()
                            if (selectedCluster != null) selectedCluster = null
                            val vp = latestViewportSize
                            val w = vp.width.toDouble()
                            val h = vp.height.toDouble()
                            if (w <= 0.0 || h <= 0.0) return@detectTransformGestures

                            val oldWorldPx = WebMercatorProjection.worldSizePx(zoom, tileSizePx)
                            val oldCenterWx = WebMercatorProjection.lonToWorldX(centerLon) * oldWorldPx
                            val oldCenterWy = WebMercatorProjection.latToWorldY(centerLat) * oldWorldPx

                            // World position under pinch centroid BEFORE zooming
                            val anchorWxNorm = (oldCenterWx + (centroid.x - w * 0.5)) / oldWorldPx
                            val anchorWyNorm = (oldCenterWy + (centroid.y - h * 0.5)) / oldWorldPx

                            val zoomDelta = if (zoomChange != 1f && zoomChange > 0f) {
                                ln(zoomChange.toDouble()) / ln(2.0)
                            } else {
                                0.0
                            }
                            val newZoom = (zoom + zoomDelta).coerceIn(
                                WebMercatorProjection.MIN_ZOOM,
                                WebMercatorProjection.MAX_ZOOM
                            )
                            val newWorldPx = WebMercatorProjection.worldSizePx(newZoom, tileSizePx)

                            // Recompute center so centroid stays pinned while applying pan
                            val newCenterWx = anchorWxNorm * newWorldPx - (centroid.x - w * 0.5) - pan.x
                            val newCenterWy = anchorWyNorm * newWorldPx - (centroid.y - h * 0.5) - pan.y

                            zoom = newZoom
                            centerLon = WebMercatorProjection.worldXToLon(newCenterWx / newWorldPx)
                            centerLat = WebMercatorProjection.worldYToLat(newCenterWy / newWorldPx)
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { tapOffset ->
                                val hit = latestVisibleClusters.asReversed().firstOrNull { c ->
                                    val left = c.screenX - pinWidthPx * 0.5f - pinHitPadPx
                                    val right = c.screenX + pinWidthPx * 0.5f + pinHitPadPx
                                    val top = c.screenY - pinHeightPx - pinHitPadPx
                                    val bottom = c.screenY + pinHitPadPx
                                    tapOffset.x in left..right && tapOffset.y in top..bottom
                                }
                                if (hit != null) {
                                    if (searchExpanded) {
                                        searchExpanded = false
                                        keyboard?.hide()
                                    }
                                    if (hit.count == 1) {
                                        scope.launch {
                                            val resolved = onResolvePhotosByIds(hit.photoIds)
                                            val first = resolved.firstOrNull() ?: return@launch
                                            onOpenPhoto(first, resolved)
                                        }
                                    } else {
                                        selectedCluster = hit
                                    }
                                } else if (searchExpanded) {
                                    searchExpanded = false
                                    keyboard?.hide()
                                } else if (selectedCluster != null) {
                                    selectedCluster = null
                                }
                            },
                            onDoubleTap = { tapOffset ->
                                val vp = latestViewportSize
                                val w = vp.width.toDouble()
                                val h = vp.height.toDouble()
                                if (w <= 0.0 || h <= 0.0) return@detectTapGestures
                                val worldPx = WebMercatorProjection.worldSizePx(zoom, tileSizePx)
                                val cWx = WebMercatorProjection.lonToWorldX(centerLon) * worldPx
                                val cWy = WebMercatorProjection.latToWorldY(centerLat) * worldPx
                                val tapLon = WebMercatorProjection.worldXToLon((cWx + tapOffset.x - w * 0.5) / worldPx)
                                val tapLat = WebMercatorProjection.worldYToLat((cWy + tapOffset.y - h * 0.5) / worldPx)
                                animateCameraTo(tapLat, tapLon, zoom + 1.5)
                            }
                        )
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Observe tileVersion so newly loaded tiles immediately trigger redraw
                    @Suppress("UNUSED_VARIABLE")
                    val redrawTick = tileVersion

                    val w = size.width.toDouble()
                    val h = size.height.toDouble()
                    if (w <= 0.0 || h <= 0.0) return@Canvas

                    val tileZ = floor(zoom).toInt().coerceIn(
                        activeStyle.minNativeZoom(resolvedProvider),
                        activeStyle.maxNativeZoom(resolvedProvider)
                    )
                    val tileCount = 1 shl tileZ
                    val scale = 2.0.pow(zoom - tileZ)
                    val drawTilePx = tileSizePx * scale
                    val worldPx = tileSizePx * 2.0.pow(zoom)

                    val centerWx = WebMercatorProjection.lonToWorldX(centerLon) * worldPx
                    val centerWy = WebMercatorProjection.latToWorldY(centerLat) * worldPx
                    val halfW = w * 0.5
                    val halfH = h * 0.5

                    val minTx = floor((centerWx - halfW) / drawTilePx).toInt()
                    val maxTx = ceil((centerWx + halfW) / drawTilePx).toInt()
                    val minTy = floor((centerWy - halfH) / drawTilePx).toInt().coerceAtLeast(0)
                    val maxTy = ceil((centerWy + halfH) / drawTilePx).toInt().coerceAtMost(tileCount - 1)

                    val tileColorFilter = if (activeStyle == MapBaseStyle.DARK && !resolvedProvider.nativeDarkTiles) {
                        DarkMapColorFilter
                    } else {
                        null
                    }

                    fun drawLayer(layer: TileLayer) {
                        for (ty in minTy..maxTy) {
                            val dstTop = (halfH + ty * drawTilePx - centerWy).roundToInt()
                            val dstBottom = (halfH + (ty + 1) * drawTilePx - centerWy).roundToInt()
                            val dstH = (dstBottom - dstTop).coerceAtLeast(1)

                            for (tx in minTx..maxTx) {
                                val wrappedTx = ((tx % tileCount) + tileCount) % tileCount
                                val dstLeft = (halfW + tx * drawTilePx - centerWx).roundToInt()
                                val dstRight = (halfW + (tx + 1) * drawTilePx - centerWx).roundToInt()
                                val dstW = (dstRight - dstLeft).coerceAtLeast(1)

                                val key = TileKey(resolvedProvider, activeStyle, layer, tileZ, wrappedTx, ty)
                                val bmp = tileLoader.getOrRequest(key)
                                if (bmp != null) {
                                    drawImage(
                                        image = bmp,
                                        dstOffset = IntOffset(dstLeft, dstTop),
                                        dstSize = IntSize(dstW, dstH),
                                        colorFilter = tileColorFilter
                                    )
                                } else if (layer == TileLayer.BASE) {
                                    // Render cropped ancestor tile while zooming/panning to prevent white flashes
                                    val ancestor = tileLoader.findCachedAncestor(key)
                                    if (ancestor != null) {
                                        val (aKey, aBmp) = ancestor
                                        val zDiff = tileZ - aKey.z
                                        val factor = 1 shl zDiff
                                        val subX = wrappedTx - (aKey.x shl zDiff)
                                        val subY = ty - (aKey.y shl zDiff)
                                        val cellW = aBmp.width.toFloat() / factor
                                        val cellH = aBmp.height.toFloat() / factor
                                        drawImage(
                                            image = aBmp,
                                            srcOffset = IntOffset((subX * cellW).roundToInt(), (subY * cellH).roundToInt()),
                                            srcSize = IntSize(ceil(cellW).toInt().coerceAtLeast(1), ceil(cellH).toInt().coerceAtLeast(1)),
                                            dstOffset = IntOffset(dstLeft, dstTop),
                                            dstSize = IntSize(dstW, dstH),
                                            colorFilter = tileColorFilter
                                        )
                                    }
                                }
                            }
                        }
                    }

                    drawLayer(TileLayer.BASE)
                    if (activeStyle == MapBaseStyle.SATELLITE) {
                        drawLayer(TileLayer.LABEL_OVERLAY)
                    }
                }

                // 2. Apple Photos-style white-bordered pointed thumbnail cluster pins
                // Pure visual layer (no per-pin pointer consumers so multi-touch pinch works anywhere).
                // Render fading-out clusters underneath surviving/entering clusters.
                for (cluster in visibleExitingClusters) {
                    androidx.compose.runtime.key("exit_${currentExitGen}_${cluster.id}") {
                        PhotoMapClusterPin(
                            cluster = cluster,
                            imageLoader = imageLoader,
                            animateEnter = false,
                            isExiting = true,
                            modifier = Modifier.offset {
                                IntOffset(
                                    x = (cluster.screenX - pinWidthPx * 0.5f).roundToInt(),
                                    y = (cluster.screenY - pinHeightPx).roundToInt()
                                )
                            }
                        )
                    }
                }
                for (cluster in visibleClusters) {
                    androidx.compose.runtime.key(cluster.id) {
                        PhotoMapClusterPin(
                            cluster = cluster,
                            imageLoader = imageLoader,
                            animateEnter = cluster.id in newlyBornPinIds,
                            isExiting = false,
                            modifier = Modifier.offset {
                                IntOffset(
                                    x = (cluster.screenX - pinWidthPx * 0.5f).roundToInt(),
                                    y = (cluster.screenY - pinHeightPx).roundToInt()
                                )
                            }
                        )
                    }
                }

                // Empty state when user has zero geolocated photos
                if (geoPhotos.isEmpty()) {
                    val emptyCardBg = when (uiStyle) {
                        UiStyle.MIUIX -> MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f)
                        UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f)
                        UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surface
                        UiStyle.MATERIAL -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    }
                    val emptyCardFg = if (isMiuix) MiuixTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface
                    val emptyCardMuted = if (isMiuix) MiuixTheme.colorScheme.onSurfaceVariantSummary else MaterialTheme.colorScheme.onSurfaceVariant
                    Surface(
                        shape = mapChrome.emptyCardShape,
                        color = emptyCardBg,
                        contentColor = emptyCardFg,
                        tonalElevation = if (uiStyle == UiStyle.MATERIAL) 4.dp else 0.dp,
                        shadowElevation = if (isMaterial1) Material1Tokens.CardElevation else 6.dp,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 32.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = if (isMiuix) MiuixTheme.colorScheme.primary else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = stringResource(R.string.photos_map_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = emptyCardFg
                            )
                            Text(
                                text = stringResource(R.string.photos_map_empty_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = emptyCardMuted
                            )
                        }
                    }
                }
            }

            // 3. Bottom-left subtle attribution & upward-expanding quick tile-provider switcher
            if (showProviderPicker) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showProviderPicker = false }
                        )
                )
            }
            Column(
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    .padding(start = 14.dp, bottom = bottomInset + if (selectedCluster != null) 280.dp else 20.dp)
            ) {
                AnimatedVisibility(
                    visible = showProviderPicker,
                    enter = expandVertically(
                        expandFrom = Alignment.Bottom,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = 520f
                        )
                    ) + fadeIn(tween(150)),
                    exit = shrinkVertically(
                        shrinkTowards = Alignment.Bottom,
                        animationSpec = tween(140)
                    ) + fadeOut(tween(120))
                ) {
                    val manualProviders = listOf(
                        MapTileProviderPreference.AMAP to ResolvedMapProvider.AMAP,
                        MapTileProviderPreference.OPENSTREETMAP to ResolvedMapProvider.OPENSTREETMAP,
                        MapTileProviderPreference.OPENTOPOMAP to ResolvedMapProvider.OPENTOPOMAP
                    )
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = mapChrome.floatingBg.copy(alpha = 0.96f),
                        shadowElevation = 6.dp,
                        border = BorderStroke(0.5.dp, mapChrome.floatingFg.copy(alpha = 0.10f))
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .widthIn(min = 168.dp)
                                .padding(6.dp)
                        ) {
                            for ((pref, resolved) in manualProviders) {
                                val selected = resolved == resolvedProvider
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (selected) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                            } else {
                                                Color.Transparent
                                            }
                                        )
                                        .clickable {
                                            onSelectProvider(pref)
                                            showProviderPicker = false
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = stringResource(pref.labelRes),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            mapChrome.floatingFg
                                        },
                                        maxLines = 1,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                AppActionTooltip(
                    label = stringResource(R.string.photos_map_provider_switch_cd),
                    preferAbove = true
                ) {
                    Surface(
                        shape = mapChrome.pillShape,
                        color = mapChrome.floatingBg.copy(alpha = 0.88f),
                        shadowElevation = 2.dp,
                        modifier = Modifier.clickable { showProviderPicker = !showProviderPicker }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = resolvedProvider.attributionText,
                                style = MaterialTheme.typography.labelSmall,
                                color = mapChrome.floatingFg.copy(alpha = 0.88f),
                                maxLines = 1
                            )
                            Icon(
                                imageVector = if (showProviderPicker) {
                                    Icons.Default.KeyboardArrowDown
                                } else {
                                    Icons.Default.KeyboardArrowUp
                                },
                                contentDescription = stringResource(R.string.photos_map_provider_switch_cd),
                                tint = mapChrome.floatingFg.copy(alpha = 0.72f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            // 3b. Bottom-right zoom & recenter floating controls
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    .padding(end = 16.dp, bottom = bottomInset + if (selectedCluster != null) 280.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (viewMode == MapViewMode.MAP) {
                    MapFloatingIconButton(
                        icon = if (useDarkVectorMap) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = stringResource(R.string.photos_map_toggle_theme),
                        chrome = mapChrome,
                        tooltipPreferAbove = true,
                        onClick = { useDarkVectorMap = !useDarkVectorMap }
                    )
                }
                MapFloatingIconButton(
                    icon = Icons.Default.MyLocation,
                    contentDescription = stringResource(R.string.photos_map_fit_all),
                    chrome = mapChrome,
                    tooltipPreferAbove = true,
                    onClick = { fitPhotos(geoPhotos, animate = true, trimOutliers = true) }
                )
                Surface(
                    shape = mapChrome.zoomGroupShape,
                    color = mapChrome.floatingBg,
                    shadowElevation = mapChrome.floatingElevation
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        AppActionTooltip(
                            label = stringResource(R.string.photos_map_zoom_in),
                            preferAbove = true
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(mapChrome.buttonSize)
                                    .clickable { animateCameraTo(centerLat, centerLon, zoom + 1.2) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(R.string.photos_map_zoom_in),
                                    tint = mapChrome.floatingFg,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        HorizontalDivider(
                            modifier = Modifier.width(24.dp),
                            thickness = mapChrome.dividerThickness,
                            color = mapChrome.floatingDivider
                        )
                        AppActionTooltip(
                            label = stringResource(R.string.photos_map_zoom_out),
                            preferAbove = true
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(mapChrome.buttonSize)
                                    .clickable { animateCameraTo(centerLat, centerLon, zoom - 1.2) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Remove,
                                    contentDescription = stringResource(R.string.photos_map_zoom_out),
                                    tint = mapChrome.floatingFg,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Viewport Grid Mode ("网格"): all photos currently inside the map viewport
            val gridBg = if (isMiuix) MiuixTheme.colorScheme.surface else MaterialTheme.colorScheme.background
            val gridMuted = if (isMiuix) MiuixTheme.colorScheme.onSurfaceVariantSummary else MaterialTheme.colorScheme.onSurfaceVariant
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(gridBg)
            ) {
                val cols = (maxWidth.value / 115f).toInt().coerceIn(3, 7)
                if (viewportGridPhotos.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.photos_map_grid_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = gridMuted
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(cols),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = 96.dp,
                            bottom = bottomInset + 32.dp,
                            start = 4.dp,
                            end = 4.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(viewportGridPhotos, key = { it.id }) { photo ->
                            PhotoGridItem(
                                photo = photo,
                                onClick = { onOpenPhoto(photo, viewportGridPhotos) },
                                imageLoader = imageLoader,
                                onBoundsChanged = { coords -> thumbnailBounds.update(photo.id, coords) }
                            )
                        }
                    }
                }
            }
        }

        // 4. Top floating bar: Back | [Map | Satellite | Grid] | Search
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top))
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MapFloatingIconButton(
                    icon = AppIcons.back(),
                    contentDescription = stringResource(R.string.photos_map_back),
                    chrome = topBarChrome,
                    onClick = {
                        when {
                            searchExpanded -> {
                                searchExpanded = false
                                searchQuery = ""
                                keyboard?.hide()
                            }
                            viewMode == MapViewMode.GRID -> viewMode = lastMapMode
                            else -> closeWithAnimation()
                        }
                    }
                )

                // Segmented [Map | Satellite | Grid] pill
                MapModeSegmentedPill(
                    selected = viewMode,
                    viewportCount = viewportGridPhotos.size,
                    chrome = topBarChrome,
                    onSelect = { mode ->
                        selectedCluster = null
                        if (mode != MapViewMode.GRID) {
                            lastMapMode = mode
                        }
                        viewMode = mode
                    }
                )

                MapFloatingIconButton(
                    icon = if (searchExpanded) AppIcons.close() else AppIcons.search(),
                    contentDescription = stringResource(R.string.photos_action_search),
                    chrome = topBarChrome,
                    onClick = {
                        searchExpanded = !searchExpanded
                        if (!searchExpanded) {
                            searchQuery = ""
                            keyboard?.hide()
                        }
                    }
                )
            }

            // Expandable place search box + offline suggestions dropdown
            AnimatedVisibility(
                visible = searchExpanded,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                val focusRequester = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    runCatching { focusRequester.requestFocus() }
                }
                val searchBg = when (uiStyle) {
                    UiStyle.MIUIX -> MiuixTheme.colorScheme.surfaceContainer.copy(alpha = 0.97f)
                    UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.97f)
                    UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surface
                    UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f)
                }
                val searchFg = if (isMiuix) MiuixTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface
                val searchMuted = if (isMiuix) MiuixTheme.colorScheme.onSurfaceVariantSummary else MaterialTheme.colorScheme.onSurfaceVariant
                val searchAccent = if (isMiuix) MiuixTheme.colorScheme.primary else MaterialTheme.colorScheme.primary
                val searchDivider = if (isMiuix) MiuixTheme.colorScheme.dividerLine else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                Surface(
                    shape = topBarChrome.searchBoxShape,
                    color = searchBg,
                    contentColor = searchFg,
                    shadowElevation = if (isMaterial1) 4.dp else 6.dp,
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .align(Alignment.CenterHorizontally)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = AppIcons.search(),
                                contentDescription = null,
                                tint = searchMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.photos_map_search_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = searchMuted
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = searchFg,
                                        fontSize = 15.sp
                                    ),
                                    cursorBrush = SolidColor(searchAccent),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            val first = filteredSuggestions.firstOrNull()
                                            if (first != null) {
                                                if (viewMode == MapViewMode.GRID) viewMode = MapViewMode.SATELLITE
                                                fitPhotos(first.photos, animate = true)
                                                searchExpanded = false
                                                keyboard?.hide()
                                            }
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                Icon(
                                    imageVector = AppIcons.close(),
                                    contentDescription = stringResource(R.string.action_close),
                                    tint = searchMuted,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable { searchQuery = "" }
                                )
                            }
                        }

                        if (filteredSuggestions.isNotEmpty()) {
                            HorizontalDivider(
                                thickness = topBarChrome.dividerThickness,
                                color = searchDivider
                            )
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                            ) {
                                items(filteredSuggestions, key = { "${it.isAggregateMatch}:${it.label}" }) { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                if (viewMode == MapViewMode.GRID) viewMode = MapViewMode.SATELLITE
                                                fitPhotos(item.photos, animate = true)
                                                searchExpanded = false
                                                keyboard?.hide()
                                            }
                                            .padding(horizontal = 16.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.LocationOn,
                                            contentDescription = null,
                                            tint = if (item.isAggregateMatch) searchAccent else searchMuted,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = if (item.isAggregateMatch) {
                                                stringResource(R.string.photos_map_search_all_in, item.label)
                                            } else {
                                                item.label
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (item.isAggregateMatch) FontWeight.SemiBold else FontWeight.Normal,
                                            color = searchFg,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = formatClusterCount(item.count),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = searchMuted
                                        )
                                    }
                                }
                            }
                        } else if (searchQuery.isNotBlank()) {
                            HorizontalDivider(
                                thickness = topBarChrome.dividerThickness,
                                color = searchDivider
                            )
                            Text(
                                text = stringResource(R.string.photos_map_search_no_result),
                                style = MaterialTheme.typography.bodySmall,
                                color = searchMuted,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                            )
                        }
                    }
                }
            }
        }

        // 5. Interactive draggable bottom sheet (swipe up to expand, swipe down to collapse/dismiss)
        val activeCluster = selectedCluster
        if (activeCluster != null && viewMode != MapViewMode.GRID) {
            MapClusterDraggableSheet(
                cluster = activeCluster,
                photos = selectedClusterPhotos,
                imageLoader = imageLoader,
                thumbnailBounds = thumbnailBounds,
                bottomInset = bottomInset,
                onOpenPhoto = onOpenPhoto,
                onDismiss = { selectedCluster = null }
            )
        }
        }
    }
}

@Composable
private fun MapClusterDraggableSheet(
    cluster: PhotoMapCluster,
    photos: List<PhotoAssetEntity>,
    imageLoader: ImageLoader,
    thumbnailBounds: ThumbnailBoundsTracker,
    bottomInset: Dp,
    onOpenPhoto: (PhotoAssetEntity, List<PhotoAssetEntity>) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val gridState = rememberLazyGridState()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val halfHeightPx = (maxHeightPx * 0.48f).coerceAtLeast(with(density) { 300.dp.toPx() }).coerceAtMost(maxHeightPx * 0.72f)
        val fullHeightPx = (maxHeightPx * 0.90f).coerceAtLeast(halfHeightPx + with(density) { 80.dp.toPx() })

        val sheetHeightAnim = remember { Animatable(0f) }
        var dragStartHeight by remember { mutableStateOf(halfHeightPx) }
        var isDismissing by remember { mutableStateOf(false) }

        // Slide smoothly into half height when sheet opens
        LaunchedEffect(Unit) {
            sheetHeightAnim.animateTo(
                targetValue = halfHeightPx,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }

        // Scroll back to top when switching to a different cluster
        LaunchedEffect(cluster.id) {
            gridState.scrollToItem(0)
        }

        fun dismissSheet() {
            if (isDismissing) return
            isDismissing = true
            scope.launch {
                sheetHeightAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
                )
                onDismiss()
            }
        }

        fun settleSheet(velocityY: Float) {
            if (isDismissing) return
            val current = sheetHeightAnim.value
            val startedNearFull = dragStartHeight > (halfHeightPx + fullHeightPx) * 0.5f

            val target: Float? = when {
                // Strong upward fling -> expand to full
                velocityY < -550f -> fullHeightPx
                // Strong downward fling
                velocityY > 550f -> {
                    if (startedNearFull && velocityY < 2200f && current > halfHeightPx * 0.85f) {
                        halfHeightPx
                    } else {
                        null // dismiss
                    }
                }
                // Position-based snap
                current < halfHeightPx * 0.68f -> null // dismiss
                current < (halfHeightPx + fullHeightPx) * 0.5f -> halfHeightPx
                else -> fullHeightPx
            }

            if (target == null) {
                dismissSheet()
            } else {
                scope.launch {
                    sheetHeightAnim.animateTo(
                        targetValue = target,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                }
            }
        }

        val isExpanded = sheetHeightAnim.value > (halfHeightPx + fullHeightPx) * 0.5f

        val draggableState = rememberDraggableState { deltaY ->
            if (isDismissing) return@rememberDraggableState
            val next = (sheetHeightAnim.value - deltaY).coerceIn(0f, fullHeightPx)
            scope.launch { sheetHeightAnim.snapTo(next) }
        }

        // NestedScrollConnection so swiping up expands Half -> Full before scrolling photos,
        // and swiping down from the top of the photo grid collapses Full -> Half -> Dismiss.
        val nestedScrollConnection = remember(halfHeightPx, fullHeightPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (isDismissing) return Offset.Zero
                    val dy = available.y
                    // Dragging UP (dy < 0): expand sheet first until it reaches full height
                    if (dy < 0f && sheetHeightAnim.value < fullHeightPx - 1f) {
                        val old = sheetHeightAnim.value
                        val next = (old - dy).coerceIn(0f, fullHeightPx)
                        val consumedY = -(next - old)
                        scope.launch { sheetHeightAnim.snapTo(next) }
                        return Offset(0f, consumedY)
                    }
                    // Dragging DOWN (dy > 0) when grid is scrolled to the very top: shrink sheet
                    val atTop = gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
                    if (dy > 0f && atTop) {
                        val old = sheetHeightAnim.value
                        val next = (old - dy).coerceIn(0f, fullHeightPx)
                        val consumedY = old - next
                        scope.launch { sheetHeightAnim.snapTo(next) }
                        return Offset(0f, consumedY)
                    }
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (isDismissing) return Velocity.Zero
                    val current = sheetHeightAnim.value
                    val atTop = gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
                    val sheetMidDrag = current < fullHeightPx - 2f
                    if (sheetMidDrag || (atTop && available.y > 150f)) {
                        dragStartHeight = if (current > (halfHeightPx + fullHeightPx) * 0.5f) fullHeightPx else halfHeightPx
                        settleSheet(available.y)
                        return available
                    }
                    return Velocity.Zero
                }
            }
        }

        val currentHeightDp = with(density) { sheetHeightAnim.value.coerceAtLeast(0f).toDp() }
        val uiStyle = LocalUiStyle.current
        val isMiuix = uiStyle == UiStyle.MIUIX
        val isOneUi = uiStyle == UiStyle.ONE_UI
        val isMaterial1 = uiStyle == UiStyle.MATERIAL1
        val sheetShape = when (uiStyle) {
            UiStyle.ONE_UI -> RoundedCornerShape(
                topStart = OneUITokens.DialogCornerRadius,
                topEnd = OneUITokens.DialogCornerRadius
            )
            UiStyle.MIUIX -> RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            UiStyle.MATERIAL1 -> RoundedCornerShape(Material1Tokens.SheetCornerRadius)
            UiStyle.MATERIAL -> RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        }
        val sheetBg = when (uiStyle) {
            UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainer
            UiStyle.MIUIX -> MiuixTheme.colorScheme.surface
            UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surface
            UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceContainerLow
        }
        val sheetFg = if (isMiuix) MiuixTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface
        val sheetMuted = if (isMiuix) MiuixTheme.colorScheme.onSurfaceVariantSummary else MaterialTheme.colorScheme.onSurfaceVariant
        val sheetChipBg = when (uiStyle) {
            UiStyle.MIUIX -> MiuixTheme.colorScheme.surfaceContainerHighest
            UiStyle.ONE_UI -> MaterialTheme.colorScheme.surfaceContainerHigh
            UiStyle.MATERIAL1 -> MaterialTheme.colorScheme.surfaceContainerHigh
            UiStyle.MATERIAL -> MaterialTheme.colorScheme.surfaceVariant
        }
        val sheetChipShape = when (uiStyle) {
            UiStyle.MATERIAL1 -> RoundedCornerShape(Material1Tokens.ButtonCornerRadius)
            UiStyle.MIUIX -> RoundedCornerShape(10.dp)
            else -> CircleShape
        }
        val sheetDividerColor = if (isMiuix) {
            MiuixTheme.colorScheme.dividerLine
        } else {
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isOneUi || isMaterial1) 1f else 0.4f)
        }
        val sheetDividerThickness = when (uiStyle) {
            UiStyle.ONE_UI -> OneUITokens.DividerThickness
            UiStyle.MATERIAL1 -> Material1Tokens.DividerThickness
            else -> 0.5.dp
        }

        Surface(
            shape = sheetShape,
            color = sheetBg,
            contentColor = sheetFg,
            shadowElevation = if (isMaterial1) 16.dp else 14.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .height(currentHeightDp)
                // Prevent stray touch events on the sheet background from falling through to the map
                .pointerInput(Unit) { detectTapGestures { } }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            ) {
                // Draggable header + handle area
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = draggableState,
                            orientation = Orientation.Vertical,
                            onDragStarted = { dragStartHeight = sheetHeightAnim.value },
                            onDragStopped = { velocity -> settleSheet(velocity) }
                        )
                ) {
                    // Drag handle pill (omitted in classic Material Design 1; tapping toggles half <-> full)
                    if (!isMaterial1) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val target = if (isExpanded) halfHeightPx else fullHeightPx
                                    scope.launch {
                                        sheetHeightAnim.animateTo(
                                            targetValue = target,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioNoBouncy,
                                                stiffness = Spring.StiffnessMediumLow
                                            )
                                        )
                                    }
                                }
                                .padding(top = 10.dp, bottom = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(if (isOneUi) 36.dp else if (isMiuix) 38.dp else 40.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(sheetMuted.copy(alpha = 0.34f))
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 16.dp,
                                vertical = if (isMaterial1) 12.dp else 6.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cluster.primaryLocationLabel ?: stringResource(R.string.photos_map_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = sheetFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.photos_map_cluster_count, formatClusterCount(cluster.count)),
                                style = MaterialTheme.typography.bodySmall,
                                color = sheetMuted
                            )
                        }

                        // Expand / Collapse toggle button
                        val toggleLabel = stringResource(
                            if (isExpanded) R.string.photos_map_sheet_collapse else R.string.photos_map_sheet_expand
                        )
                        AppActionTooltip(label = toggleLabel, preferAbove = true) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(sheetChipShape)
                                    .background(sheetChipBg)
                                    .clickable {
                                        val target = if (isExpanded) halfHeightPx else fullHeightPx
                                        scope.launch {
                                            sheetHeightAnim.animateTo(
                                                targetValue = target,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessMediumLow
                                                )
                                            )
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                                    contentDescription = toggleLabel,
                                    tint = sheetMuted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        AppActionTooltip(label = stringResource(R.string.action_close), preferAbove = true) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(sheetChipShape)
                                    .background(sheetChipBg)
                                    .clickable { dismissSheet() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = AppIcons.close(),
                                    contentDescription = stringResource(R.string.action_close),
                                    tint = sheetMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(
                    thickness = sheetDividerThickness,
                    color = sheetDividerColor
                )

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(nestedScrollConnection)
                ) {
                    val cols = (maxWidth.value / 105f).toInt().coerceIn(3, 6)
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(cols),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 4.dp,
                            end = 4.dp,
                            top = 4.dp,
                            bottom = bottomInset + 20.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(photos, key = { it.id }) { photo ->
                            PhotoGridItem(
                                photo = photo,
                                onClick = { onOpenPhoto(photo, photos) },
                                imageLoader = imageLoader,
                                onBoundsChanged = { coords -> thumbnailBounds.update(photo.id, coords) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoMapClusterPin(
    cluster: PhotoMapCluster,
    imageLoader: ImageLoader,
    animateEnter: Boolean,
    isExiting: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cover = cluster.coverPhoto
    val imageModel = remember(cover.id, cover.masterId, cover.thumbUrl != null, cover.sessionGeneration) {
        ICloudImageModel.fromEntity(
            PhotoAssetEntity(
                id = cover.id,
                masterId = cover.masterId,
                filename = cover.filename,
                assetDate = cover.assetDate,
                addedDate = cover.assetDate,
                isFavorite = false,
                isHidden = false,
                duration = cover.duration,
                mediaType = cover.mediaType,
                thumbUrl = cover.thumbUrl,
                urlFetchedAt = cover.urlFetchedAt,
                sessionGeneration = cover.sessionGeneration
            ),
            ICloudImageModel.Quality.THUMB
        )
    }

    val animProgress = remember {
        Animatable(
            when {
                isExiting -> 1f
                animateEnter -> 0f
                else -> 1f
            }
        )
    }
    LaunchedEffect(isExiting, animateEnter) {
        if (isExiting) {
            animProgress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)
            )
        } else if (animateEnter && animProgress.value < 1f) {
            animProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
            )
        }
    }

    val p = animProgress.value
    val scale = 0.76f + 0.24f * p
    val isMaterial1 = LocalUiStyle.current == UiStyle.MATERIAL1
    val pinOuterCorner = if (isMaterial1) 4.dp else 11.dp
    val pinInnerCorner = if (isMaterial1) 2.dp else 9.dp
    val badgeCorner = if (isMaterial1) 2.dp else 5.dp

    Column(
        modifier = modifier
            .width(60.dp)
            .graphicsLayer {
                alpha = p
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0.5f, 1f)
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .shadow(elevation = 6.dp, shape = RoundedCornerShape(pinOuterCorner), clip = false)
                .clip(RoundedCornerShape(pinOuterCorner))
                .background(Color(0xFF1E2633))
                .border(width = 2.5.dp, color = Color.White, shape = RoundedCornerShape(pinOuterCorner))
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(imageModel)
                    .size(180)
                    .crossfade(120)
                    .build(),
                imageLoader = imageLoader,
                contentDescription = cluster.primaryLocationLabel,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(2.dp)
                    .clip(RoundedCornerShape(pinInnerCorner))
            )

            if (cluster.count > 1) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 4.dp, bottom = 4.dp)
                        .clip(RoundedCornerShape(badgeCorner))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = formatClusterCount(cluster.count),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            } else if (cover.mediaType == "VIDEO") {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        }

        // Pointed white speech-bubble tail anchoring directly on the GPS location
        Canvas(
            modifier = Modifier
                .width(14.dp)
                .height(8.dp)
        ) {
            val path = Path().apply {
                moveTo(0f, 0f)
                lineTo(size.width, 0f)
                lineTo(size.width * 0.5f, size.height)
                close()
            }
            drawPath(path = path, color = Color.White)
        }
    }
}

private data class MapChromeTokens(
    val buttonShape: androidx.compose.ui.graphics.Shape,
    val zoomGroupShape: androidx.compose.ui.graphics.Shape,
    val pillShape: androidx.compose.ui.graphics.Shape,
    val pillItemShape: androidx.compose.ui.graphics.Shape,
    val searchBoxShape: androidx.compose.ui.graphics.Shape,
    val emptyCardShape: androidx.compose.ui.graphics.Shape,
    val buttonSize: androidx.compose.ui.unit.Dp,
    val floatingBg: Color,
    val floatingFg: Color,
    val floatingDivider: Color,
    val floatingElevation: androidx.compose.ui.unit.Dp,
    val dividerThickness: androidx.compose.ui.unit.Dp,
    val selectedBg: Color,
    val selectedFg: Color,
    val unselectedFg: Color
)

@Composable
private fun rememberMapChromeTokens(
    uiStyle: UiStyle,
    isDarkChrome: Boolean
): MapChromeTokens {
    val cs = MaterialTheme.colorScheme
    return when (uiStyle) {
        UiStyle.MATERIAL1 -> {
            val bg = if (isDarkChrome) Material1Tokens.DarkPaper.copy(alpha = 0.94f) else Material1Tokens.LightPaper.copy(alpha = 0.96f)
            val fg = if (isDarkChrome) Material1Tokens.DarkOnSurface else Material1Tokens.LightOnSurface
            val muted = if (isDarkChrome) Material1Tokens.DarkOnSurfaceVariant else Material1Tokens.LightOnSurfaceVariant
            MapChromeTokens(
                buttonShape = RoundedCornerShape(Material1Tokens.ButtonCornerRadius),
                zoomGroupShape = RoundedCornerShape(Material1Tokens.CardCornerRadius),
                pillShape = RoundedCornerShape(Material1Tokens.CardCornerRadius),
                pillItemShape = RoundedCornerShape(Material1Tokens.ButtonCornerRadius),
                searchBoxShape = RoundedCornerShape(Material1Tokens.CardCornerRadius),
                emptyCardShape = RoundedCornerShape(Material1Tokens.CardCornerRadius),
                buttonSize = 42.dp,
                floatingBg = bg,
                floatingFg = fg,
                floatingDivider = if (isDarkChrome) Material1Tokens.DarkDivider else Material1Tokens.LightDivider,
                floatingElevation = 4.dp,
                dividerThickness = Material1Tokens.DividerThickness,
                selectedBg = cs.primary,
                selectedFg = cs.onPrimary,
                unselectedFg = muted
            )
        }

        UiStyle.ONE_UI -> {
            val bg = if (isDarkChrome) OneUITokens.DarkCardHigh.copy(alpha = 0.90f) else OneUITokens.LightCard.copy(alpha = 0.94f)
            val fg = if (isDarkChrome) OneUITokens.DarkOnSurface else OneUITokens.LightOnSurface
            val muted = if (isDarkChrome) OneUITokens.DarkOnSurfaceVariant else OneUITokens.LightOnSurfaceVariant
            MapChromeTokens(
                buttonShape = CircleShape,
                zoomGroupShape = RoundedCornerShape(22.dp),
                pillShape = CircleShape,
                pillItemShape = CircleShape,
                searchBoxShape = RoundedCornerShape(OneUITokens.CardCornerRadius),
                emptyCardShape = RoundedCornerShape(OneUITokens.CardCornerRadius),
                buttonSize = 44.dp,
                floatingBg = bg,
                floatingFg = fg,
                floatingDivider = if (isDarkChrome) OneUITokens.DarkDivider else OneUITokens.LightDivider,
                floatingElevation = 4.dp,
                dividerThickness = OneUITokens.DividerThickness,
                selectedBg = if (isDarkChrome) OneUITokens.SegmentSelected else cs.primaryContainer,
                selectedFg = if (isDarkChrome) Color.White else cs.onPrimaryContainer,
                unselectedFg = muted
            )
        }

        UiStyle.MIUIX -> {
            val mc = MiuixTheme.colorScheme
            val bg = if (isDarkChrome) Color(0xD8202226) else Color(0xF2FFFFFF)
            val fg = if (isDarkChrome) Color(0xFFF4F5F7) else Color(0xFF1A1C1E)
            val muted = if (isDarkChrome) Color(0xB8FFFFFF) else Color(0x99000000)
            MapChromeTokens(
                buttonShape = RoundedCornerShape(14.dp),
                zoomGroupShape = RoundedCornerShape(14.dp),
                pillShape = RoundedCornerShape(14.dp),
                pillItemShape = RoundedCornerShape(11.dp),
                searchBoxShape = RoundedCornerShape(18.dp),
                emptyCardShape = RoundedCornerShape(16.dp),
                buttonSize = 42.dp,
                floatingBg = bg,
                floatingFg = fg,
                floatingDivider = (if (isDarkChrome) Color.White else Color.Black).copy(alpha = 0.12f),
                floatingElevation = 4.dp,
                dividerThickness = 0.5.dp,
                selectedBg = if (isDarkChrome) mc.primary.copy(alpha = 0.88f) else mc.primary,
                selectedFg = mc.onPrimary,
                unselectedFg = muted
            )
        }

        UiStyle.MATERIAL -> {
            val bg = if (isDarkChrome) {
                if (cs.surface.luminance() < 0.5f) cs.surfaceContainerHigh.copy(alpha = 0.92f)
                else Color(0xDC1C222B)
            } else {
                if (cs.surface.luminance() >= 0.5f) cs.surfaceContainerHigh.copy(alpha = 0.96f)
                else Color(0xF5FFFFFF)
            }
            val fg = if (isDarkChrome) Color.White else Color(0xFF1C222B)
            val muted = if (isDarkChrome) Color(0xCCFFFFFF) else Color(0xFF475569)
            MapChromeTokens(
                buttonShape = CircleShape,
                zoomGroupShape = RoundedCornerShape(22.dp),
                pillShape = CircleShape,
                pillItemShape = CircleShape,
                searchBoxShape = RoundedCornerShape(28.dp),
                emptyCardShape = RoundedCornerShape(24.dp),
                buttonSize = 44.dp,
                floatingBg = bg,
                floatingFg = fg,
                floatingDivider = (if (isDarkChrome) Color.White else Color.Black).copy(alpha = 0.14f),
                floatingElevation = 4.dp,
                dividerThickness = 0.5.dp,
                selectedBg = cs.primaryContainer,
                selectedFg = cs.onPrimaryContainer,
                unselectedFg = muted
            )
        }
    }
}

@Composable
private fun MapModeSegmentedPill(
    selected: MapViewMode,
    viewportCount: Int,
    chrome: MapChromeTokens,
    onSelect: (MapViewMode) -> Unit
) {
    val items = listOf(
        MapViewMode.MAP to stringResource(R.string.photos_map_mode_map),
        MapViewMode.SATELLITE to stringResource(R.string.photos_map_mode_satellite),
        MapViewMode.GRID to if (selected == MapViewMode.GRID && viewportCount > 0) {
            "${stringResource(R.string.photos_map_mode_grid)} · $viewportCount"
        } else {
            stringResource(R.string.photos_map_mode_grid)
        }
    )
    if (LocalUiStyle.current == UiStyle.MATERIAL) {
        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
        Row(
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { index, (mode, label) ->
                val isSelected = mode == selected
                TonalToggleButton(
                    checked = isSelected,
                    onCheckedChange = { onSelect(mode) },
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        items.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    colors = ToggleButtonDefaults.tonalToggleButtonColors(
                        containerColor = chrome.floatingBg,
                        contentColor = chrome.unselectedFg,
                        checkedContainerColor = chrome.selectedBg,
                        checkedContentColor = chrome.selectedFg
                    ),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = chrome.floatingElevation,
                        pressedElevation = chrome.floatingElevation + 2.dp
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .semantics { role = Role.Tab }
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        return
    }
    Surface(
        shape = chrome.pillShape,
        color = chrome.floatingBg,
        shadowElevation = chrome.floatingElevation
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for ((mode, label) in items) {
                val isSelected = mode == selected
                Box(
                    modifier = Modifier
                        .clip(chrome.pillItemShape)
                        .background(if (isSelected) chrome.selectedBg else Color.Transparent)
                        .clickable { onSelect(mode) }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (isSelected) chrome.selectedFg else chrome.unselectedFg,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun MapFloatingIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    chrome: MapChromeTokens,
    tooltipPreferAbove: Boolean = false,
    onClick: () -> Unit
) {
    val isM3E = LocalUiStyle.current == UiStyle.MATERIAL
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val effectiveShape = if (isM3E) {
        @OptIn(ExperimentalMaterial3ExpressiveApi::class)
        val cornerRadius by animateDpAsState(
            targetValue = if (isPressed) 12.dp else chrome.buttonSize / 2,
            animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
            label = "m3eMapFabCorner"
        )
        RoundedCornerShape(cornerRadius)
    } else {
        chrome.buttonShape
    }
    AppActionTooltip(
        label = contentDescription,
        preferAbove = tooltipPreferAbove
    ) {
        Surface(
            shape = effectiveShape,
            color = chrome.floatingBg,
            shadowElevation = chrome.floatingElevation,
            modifier = Modifier
                .size(chrome.buttonSize)
                .clip(effectiveShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = chrome.floatingFg,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// Luminance-inverting + 180° hue-preserving dark-mode color matrix (Rec.709 weights).
// Converts AMap light tiles into a deep dark-slate basemap while keeping oceans navy blue,
// parks forest green, and Chinese street/city labels crisp off-white — zero extra API calls.
private val DarkMapColorFilter: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0.505f, -1.258f, -0.127f, 0f, 248f,
            -0.375f, -0.378f, -0.127f, 0f, 253f,
            -0.375f, -1.258f, 0.753f, 0f, 262f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

private fun formatClusterCount(count: Int): String =
    NumberFormat.getIntegerInstance(Locale.US).format(count)
