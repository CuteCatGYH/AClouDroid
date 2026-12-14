package app.acloudroid.qwq.feature.drive.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import app.acloudroid.qwq.R
import app.acloudroid.qwq.di.rememberAppContainer
import app.acloudroid.qwq.feature.drive.data.DriveRepository
import app.acloudroid.qwq.feature.drive.data.db.DriveItemEntity
import app.acloudroid.qwq.feature.photos.data.image.ICloudImageLoaderFactory
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "DriveMediaViewer"

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "heic", "heif", "gif", "webp", "bmp")
private val VIDEO_EXTENSIONS = setOf("mp4", "mov", "m4v", "avi", "mkv")

fun isMediaDriveItem(extension: String?): Boolean {
    val ext = extension?.lowercase()?.trim() ?: return false
    return ext in IMAGE_EXTENSIONS || ext in VIDEO_EXTENSIONS
}

fun isVideoDriveItem(extension: String?): Boolean {
    val ext = extension?.lowercase()?.trim() ?: return false
    return ext in VIDEO_EXTENSIONS
}

/**
 * Shared LRU disk cache (`cache/drive_video_stream/`, 200 MB) for ExoPlayer progressive HTTP
 * video streaming. Keyed by stable `drive_video_<drivewsid>` so already-buffered byte ranges
 * survive signed CDN URL refreshes and replay/seek without re-downloading.
 */
@OptIn(UnstableApi::class)
private object DriveVideoStreamCache {
    private const val MAX_CACHE_BYTES = 200L * 1024 * 1024

    @Volatile
    private var instance: SimpleCache? = null

    fun get(context: Context): SimpleCache {
        return instance ?: synchronized(this) {
            instance ?: run {
                val appCtx = context.applicationContext
                val dir = File(appCtx.cacheDir, "drive_video_stream").apply {
                    if (!exists()) mkdirs()
                }
                val evictor = LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)
                val dbProvider = StandaloneDatabaseProvider(appCtx)
                SimpleCache(dir, evictor, dbProvider).also { instance = it }
            }
        }
    }
}

/**
 * Fullscreen in-app media viewer overlay for Drive images and videos.
 *
 * Videos stream progressively via HTTP Range + ExoPlayer [SimpleCache] ("buffer-as-you-play")
 * unless already downloaded locally, so large videos start playing within seconds instead of
 * waiting for the entire file to download first.
 */
@Composable
fun DriveMediaViewer(
    item: DriveItemEntity,
    repository: DriveRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isVideo = isVideoDriveItem(item.extension)
    val scope = rememberCoroutineScope()

    var mediaUri by remember(item.drivewsid) { mutableStateOf<Uri?>(null) }
    var isRemoteStream by remember(item.drivewsid) { mutableStateOf(false) }
    var isLoading by remember(item.drivewsid) { mutableStateOf(true) }
    var errorMessage by remember(item.drivewsid) { mutableStateOf<String?>(null) }
    var reloadNonce by remember(item.drivewsid) { mutableLongStateOf(0L) }

    LaunchedEffect(item.drivewsid, reloadNonce) {
        isLoading = true
        errorMessage = null

        // 1. Reuse already-downloaded file in Downloads or local preview cache when available
        val downloadedOutcome = repository.checkDownloadedFile(item)
        if (downloadedOutcome?.uri != null) {
            mediaUri = downloadedOutcome.uri
            isRemoteStream = false
            isLoading = false
            return@LaunchedEffect
        }

        val cachedFile = withContext(Dispatchers.IO) {
            repository.previewCache.findPreviewFile(item.drivewsid)
        }
        if (cachedFile != null && cachedFile.length() > 0) {
            mediaUri = Uri.fromFile(cachedFile)
            isRemoteStream = false
            isLoading = false
            return@LaunchedEffect
        }

        // 2. For videos: mint the signed CDN URL and stream progressively via ExoPlayer + SimpleCache
        if (isVideo) {
            val streamResult = repository.fetchVideoStreamUrl(item.drivewsid)
            streamResult.fold(
                onSuccess = { url ->
                    mediaUri = Uri.parse(url)
                    isRemoteStream = true
                    isLoading = false
                },
                onFailure = { err ->
                    errorMessage = err.message ?: context.getString(R.string.drive_media_err_fetch)
                    isLoading = false
                }
            )
            return@LaunchedEffect
        }

        // 3. For images: fetch into sandbox preview cache
        val result = repository.fetchFileToPreviewCache(item)
        result.fold(
            onSuccess = { file ->
                mediaUri = Uri.fromFile(file)
                isRemoteStream = false
                isLoading = false
            },
            onFailure = { err ->
                errorMessage = err.message ?: context.getString(R.string.drive_media_err_fetch)
                isLoading = false
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
        // Media Content Area
        if (mediaUri != null) {
            if (isVideo) {
                DriveVideoPlayer(
                    uri = mediaUri!!,
                    cacheKey = "drive_video_${item.drivewsid}",
                    isRemoteStream = isRemoteStream,
                    onRefreshExpiredUrl = {
                        scope.launch {
                            val refreshed = repository.fetchVideoStreamUrl(item.drivewsid).getOrNull()
                            if (!refreshed.isNullOrBlank()) {
                                mediaUri = Uri.parse(refreshed)
                            }
                        }
                    }
                )
            } else {
                DriveImageViewer(uri = mediaUri!!, title = item.name)
            }
        }

        // Loading Indicator
        if (isLoading) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(
                    size = 32.dp,
                    color = Color.White
                )
                Spacer(modifier = Modifier.size(12.dp))
                Text(text = stringResource(R.string.drive_media_preparing), color = Color.White)
            }
        }

        // Error Message
        if (errorMessage != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = errorMessage!!, color = Color.Red)
                Spacer(modifier = Modifier.size(12.dp))
                Button(onClick = { reloadNonce += 1L }) {
                    Text(text = "重试")
                }
            }
        }

        // Top Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopStart)
                .background(Color.Black.copy(alpha = 0.5f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = Color.White
                )
            }
            Text(
                text = item.displayName,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )
        }
        }
    }
}

@Composable
private fun DriveImageViewer(uri: Uri, title: String) {
    val context = LocalContext.current
    val appContainer = rememberAppContainer()
    val imageLoader = remember(context, appContainer) {
        ICloudImageLoaderFactory.get(context, appContainer)
    }

    AsyncImage(
        model = ImageRequest.Builder(context)
            .data(uri)
            .crossfade(true)
            .build(),
        imageLoader = imageLoader,
        contentDescription = title,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize()
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun DriveVideoPlayer(
    uri: Uri,
    cacheKey: String,
    isRemoteStream: Boolean,
    onRefreshExpiredUrl: () -> Unit
) {
    val context = LocalContext.current
    var isBuffering by remember(uri) { mutableStateOf(true) }
    var playerError by remember(uri) { mutableStateOf<String?>(null) }
    var lastPositionMs by remember(cacheKey) { mutableLongStateOf(0L) }
    var retriedExpiry by remember(cacheKey) { mutableStateOf(false) }

    val exoPlayer = remember(uri) {
        val builder = ExoPlayer.Builder(context)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        /* minBufferMs = */ 5_000,
                        /* maxBufferMs = */ 15_000,
                        /* bufferForPlaybackMs = */ 1_000,
                        /* bufferForPlaybackAfterRebufferMs = */ 2_000
                    )
                    .setTargetBufferBytes(16 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build()
            )

        if (isRemoteStream) {
            val cache = DriveVideoStreamCache.get(context)
            val httpFactory = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)
            val upstreamFactory = DefaultDataSource.Factory(context, httpFactory)
            val cacheSinkFactory = CacheDataSink.Factory()
                .setCache(cache)
                .setFragmentSize(2L * 1024 * 1024)
            val cacheDataSourceFactory = CacheDataSource.Factory()
                .setCache(cache)
                .setCacheWriteDataSinkFactory(cacheSinkFactory)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            builder.setMediaSourceFactory(DefaultMediaSourceFactory(cacheDataSourceFactory))
        }

        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setCustomCacheKey(cacheKey)
            .build()

        builder.build().apply {
            setMediaItem(mediaItem)
            prepare()
            if (lastPositionMs > 0L) {
                seekTo(lastPositionMs)
            }
            playWhenReady = true
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    isBuffering = state == Player.STATE_BUFFERING
                    if (state == Player.STATE_READY) {
                        playerError = null
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    lastPositionMs = currentPosition.coerceAtLeast(0L)
                    val code = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                    Log.w(TAG, "DriveVideoPlayer error code=$code msg=${error.errorCodeName}", error)
                    if (isRemoteStream && (code == 403 || code == 410) && !retriedExpiry) {
                        retriedExpiry = true
                        onRefreshExpiredUrl()
                    } else {
                        isBuffering = false
                        playerError = if (code != null) {
                            "视频流加载失败 (HTTP $code)"
                        } else {
                            "视频播放失败 (${error.errorCodeName})"
                        }
                    }
                }
            })
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            lastPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            exoPlayer.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        AndroidView(
            factory = { ctx ->
                (android.view.LayoutInflater.from(ctx).inflate(
                    R.layout.view_texture_player, null, false
                ) as PlayerView).apply {
                    player = exoPlayer
                    useController = true
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering && playerError == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(
                    size = 32.dp,
                    color = Color.White
                )
                Spacer(modifier = Modifier.size(10.dp))
                Text(text = "正在缓冲视频…", color = Color.White)
            }
        }

        if (playerError != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = playerError!!, color = Color.Red)
                Spacer(modifier = Modifier.size(10.dp))
                Button(onClick = {
                    playerError = null
                    isBuffering = true
                    retriedExpiry = false
                    if (isRemoteStream) {
                        onRefreshExpiredUrl()
                    } else {
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    }
                }) {
                    Text(text = "重新播放")
                }
            }
        }
    }
}
