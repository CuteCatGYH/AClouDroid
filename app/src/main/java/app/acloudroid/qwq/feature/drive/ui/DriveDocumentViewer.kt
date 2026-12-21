package app.acloudroid.qwq.feature.drive.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.design.AppActionTooltip
import app.acloudroid.qwq.feature.drive.data.DriveRepository
import app.acloudroid.qwq.feature.drive.data.db.DriveItemEntity
import app.acloudroid.qwq.feature.drive.preview.DriveDocumentHtmlRenderer
import app.acloudroid.qwq.feature.drive.preview.DriveDocumentType
import app.acloudroid.qwq.feature.drive.preview.RenderedDocumentHtml
import app.acloudroid.qwq.feature.drive.preview.resolveDocumentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Full-screen in-app document viewer supporting PDF (native [PdfRenderer]), Office
 * (DOCX / XLSX / PPTX + legacy DOC / PPT), Markdown (rendered & raw source), and TXT / CSV / code.
 *
 * Downloads the file into the sandboxed `cache/drive_preview/` directory on demand, renders
 * strictly locally (zero third-party cloud leakage), and offers 1-tap Download, Share, and
 * Open-in-External-App actions.
 */
@Composable
fun DriveDocumentViewer(
    item: DriveItemEntity,
    repository: DriveRepository,
    onDownloadClick: () -> Unit,
    onShareClick: () -> Unit,
    onOpenExternal: (File?) -> Unit,
    onDismiss: () -> Unit
) {
    val docType = remember(item.drivewsid, item.extension, item.name) {
        resolveDocumentType(item.extension, item.name) ?: DriveDocumentType.TEXT
    }
    val darkTheme = isSystemInDarkTheme()

    var localFile by remember(item.drivewsid) { mutableStateOf<File?>(null) }
    var downloadProgress by remember(item.drivewsid) { mutableIntStateOf(0) }
    var isFetching by remember(item.drivewsid) { mutableStateOf(true) }
    var errorMessage by remember(item.drivewsid) { mutableStateOf<String?>(null) }
    var markdownAsRaw by remember(item.drivewsid) { mutableStateOf(false) }

    LaunchedEffect(item.drivewsid) {
        isFetching = true
        errorMessage = null
        downloadProgress = 0
        val result = repository.fetchFileToPreviewCache(item) { pct ->
            downloadProgress = pct.coerceIn(0, 100)
        }
        result.fold(
            onSuccess = { file ->
                localFile = file
                isFetching = false
            },
            onFailure = { err ->
                errorMessage = err.message ?: "文档加载失败"
                isFetching = false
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
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                    ) {
                        Text(
                            text = item.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            append(docType.badgeLabel)
                            if (item.size > 0L) {
                                append(" · ")
                                append(formatPreviewSize(item.size))
                            }
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (docType == DriveDocumentType.MARKDOWN && localFile != null) {
                        val mdLabel = stringResource(
                            if (markdownAsRaw) R.string.drive_doc_markdown_preview else R.string.drive_doc_markdown_source
                        )
                        AppActionTooltip(label = mdLabel) {
                            IconButton(onClick = { markdownAsRaw = !markdownAsRaw }) {
                                Icon(
                                    imageVector = if (markdownAsRaw) Icons.Default.Visibility else Icons.Default.Code,
                                    contentDescription = mdLabel,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    AppActionTooltip(label = stringResource(R.string.drive_action_download)) {
                        IconButton(onClick = onDownloadClick) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = stringResource(R.string.drive_action_download),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AppActionTooltip(label = stringResource(R.string.drive_action_share)) {
                        IconButton(onClick = onShareClick) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = stringResource(R.string.drive_action_share),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AppActionTooltip(label = stringResource(R.string.drive_doc_open_external)) {
                        IconButton(onClick = { onOpenExternal(localFile) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = stringResource(R.string.drive_doc_open_external),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Body
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        isFetching -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(horizontal = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(size = 32.dp)
                                Text(
                                    text = if (downloadProgress > 0) {
                                        "正在加载文档 ($downloadProgress%)…"
                                    } else {
                                        "正在准备文档预览…"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (downloadProgress > 0) {
                                    app.acloudroid.qwq.ui.design.AppLinearProgressIndicator(
                                        progress = downloadProgress / 100f,
                                        modifier = Modifier.fillMaxWidth(0.6f)
                                    )
                                }
                            }
                        }

                        errorMessage != null || localFile == null -> {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = errorMessage ?: "无法预览此文档",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Button(onClick = { onOpenExternal(localFile) }) {
                                    Text("用其他应用打开")
                                }
                            }
                        }

                        docType == DriveDocumentType.PDF -> {
                            PdfDocumentContent(
                                file = localFile!!,
                                onOpenExternal = { onOpenExternal(localFile) }
                            )
                        }

                        else -> {
                            HtmlDocumentContent(
                                file = localFile!!,
                                docType = docType,
                                darkTheme = darkTheme,
                                markdownAsRaw = markdownAsRaw
                            )
                        }
                    }
                }
            }
        }
    }
}

private class PdfRenderSession(
    val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer,
    val pageCount: Int,
    val pageRatios: List<Float>
) {
    private val mutex = Mutex()
    private val cache = object : LruCache<Int, Bitmap>(24 * 1024) { // 24 MB in KB
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount / 1024
    }

    suspend fun renderPage(index: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(index)?.takeIf { !it.isRecycled }?.let { return@withContext it }
        mutex.withLock {
            cache.get(index)?.takeIf { !it.isRecycled }?.let { return@withLock it }
            runCatching {
                renderer.openPage(index).use { page ->
                    val width = targetWidthPx.coerceIn(480, 1800)
                    val height = ((width.toFloat() / page.width.coerceAtLeast(1)) * page.height.coerceAtLeast(1))
                        .toInt()
                        .coerceIn(480, 3200)
                    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(index, bmp)
                    bmp
                }
            }.getOrNull()
        }
    }

    fun close() {
        cache.evictAll()
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

@Composable
private fun PdfDocumentContent(
    file: File,
    onOpenExternal: () -> Unit
) {
    var session by remember(file.absolutePath) { mutableStateOf<PdfRenderSession?>(null) }
    var loadError by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        loadError = null
        val opened = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                val count = renderer.pageCount
                val ratios = List(count) { idx ->
                    renderer.openPage(idx).use { p ->
                        (p.width.toFloat() / p.height.coerceAtLeast(1)).coerceIn(0.4f, 2.5f)
                    }
                }
                PdfRenderSession(pfd, renderer, count, ratios)
            }
        }
        opened.fold(
            onSuccess = { session = it },
            onFailure = { loadError = "PDF 打开失败（可能受密码保护或已损坏）" }
        )
    }

    DisposableEffect(session) {
        val current = session
        onDispose { current?.close() }
    }

    val activeSession = session
    if (loadError != null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Text(loadError!!, color = MaterialTheme.colorScheme.error)
                Button(onClick = onOpenExternal) { Text("用其他应用打开") }
            }
        }
        return
    }

    if (activeSession == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(size = 32.dp)
        }
        return
    }

    val listState = rememberLazyListState()
    val currentPage by remember(activeSession) {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceIn(1, activeSession.pageCount.coerceAtLeast(1)) }
    }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (zoomScale * zoomChange).coerceIn(1f, 3f)
        zoomScale = nextScale
        panOffset = if (nextScale <= 1.01f) Offset.Zero else panOffset + panChange
    }

    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val renderWidthPx = remember(screenWidthDp, density) {
        (with(density) { screenWidthDp.dp.toPx() } * 1.4f).toInt().coerceIn(720, 1600)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (zoomScale > 1.05f) {
                            zoomScale = 1f
                            panOffset = Offset.Zero
                        } else {
                            zoomScale = 2f
                        }
                    }
                )
            }
            .then(if (zoomScale > 1.01f) Modifier.transformable(transformState) else Modifier)
    ) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panOffset.x
                    translationY = panOffset.y
                }
        ) {
            items(count = activeSession.pageCount, key = { it }) { pageIdx ->
                PdfPageCard(
                    session = activeSession,
                    pageIndex = pageIdx,
                    aspectRatio = activeSession.pageRatios.getOrElse(pageIdx) { 0.707f },
                    renderWidthPx = renderWidthPx
                )
            }
        }

        if (activeSession.pageCount > 0) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.62f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp)
            ) {
                Text(
                    text = "$currentPage / ${activeSession.pageCount}",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun PdfPageCard(
    session: PdfRenderSession,
    pageIndex: Int,
    aspectRatio: Float,
    renderWidthPx: Int
) {
    var bitmap by remember(session, pageIndex) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(session, pageIndex, renderWidthPx) {
        bitmap = session.renderPage(pageIndex, renderWidthPx)
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = Color.White,
        shadowElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
    ) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "第 ${pageIndex + 1} 页",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(size = 28.dp)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HtmlDocumentContent(
    file: File,
    docType: DriveDocumentType,
    darkTheme: Boolean,
    markdownAsRaw: Boolean
) {
    val context = LocalContext.current
    var rendered by remember(file.absolutePath, docType, darkTheme, markdownAsRaw) {
        mutableStateOf<RenderedDocumentHtml?>(null)
    }

    LaunchedEffect(file.absolutePath, docType, darkTheme, markdownAsRaw) {
        rendered = withContext(Dispatchers.IO) {
            DriveDocumentHtmlRenderer.renderFile(
                file = file,
                type = docType,
                darkTheme = darkTheme,
                markdownAsRaw = markdownAsRaw
            )
        }
    }

    val result = rendered
    if (result == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                app.acloudroid.qwq.ui.design.AppCircularProgressIndicator(size = 32.dp)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "正在解析文档内容…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (!result.warningNote.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = result.warningNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        var lastLoadedHtml by remember { mutableStateOf<String?>(null) }

        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    settings.apply {
                        // JS enabled strictly for local XLSX sheet-tab switching; local file/content
                        // access is disabled and external navigations open in the system browser.
                        javaScriptEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        domStorageEnabled = false
                        useWideViewPort = true
                        loadWithOverviewMode = false
                        setSupportZoom(true)
                        builtInZoomControls = true
                        displayZoomControls = false
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val uri = request?.url ?: return true
                            val scheme = uri.scheme?.lowercase().orEmpty()
                            if (scheme == "http" || scheme == "https") {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                            return true
                        }
                    }
                    lastLoadedHtml = result.html
                    loadDataWithBaseURL("https://local.preview/", result.html, "text/html", "UTF-8", null)
                }
            },
            update = { webView ->
                if (lastLoadedHtml != result.html) {
                    lastLoadedHtml = result.html
                    webView.loadDataWithBaseURL("https://local.preview/", result.html, "text/html", "UTF-8", null)
                }
            },
            onRelease = { webView ->
                webView.stopLoading()
                webView.destroy()
            }
        )
    }
}

private fun formatPreviewSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
    bytes >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", bytes / (1L shl 10).toDouble())
    else -> "$bytes B"
}
