package app.acloudroid.qwq.feature.photos.ai.model

import android.content.Context
import android.net.Uri
import android.util.Log
import app.acloudroid.qwq.data.settings.AiVisionTier
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.photos.ai.work.AiIndexScheduler
import app.acloudroid.qwq.util.AppleUrlPolicy
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class AiPackStatus(
    val packId: AiModelPackId,
    val isReady: Boolean,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val isDownloading: Boolean,
    val currentFileLabel: String? = null,
    val errorMessage: String? = null
)

data class AiModelsUiState(
    val packs: Map<AiModelPackId, AiPackStatus> = emptyMap(),
    val totalStorageBytes: Long = 0L
) {
    val hasLightweightVision: Boolean get() = packs[AiModelPackId.VISION_FACE_PET]?.isReady == true
    val hasBalancedVision: Boolean get() = packs[AiModelPackId.VISION_BALANCED]?.isReady == true
    val hasFlagshipFaceVision: Boolean get() = packs[AiModelPackId.VISION_FLAGSHIP_FACE]?.isReady == true
    val hasFlagshipPetReid: Boolean get() = packs[AiModelPackId.VISION_FLAGSHIP_PET]?.isReady == true
    val hasVisionFacePet: Boolean get() = hasLightweightVision || hasBalancedVision || hasFlagshipFaceVision
    val hasOcr: Boolean get() = packs[AiModelPackId.OCR_CH_EN]?.isReady == true
    val hasSemantic: Boolean get() = packs[AiModelPackId.SEMANTIC_SIGLIP2]?.isReady == true
    val hasAnyPackReady: Boolean get() = packs.values.any { it.isReady }
    val isAnyDownloading: Boolean get() = packs.values.any { it.isDownloading }

    fun isTierReady(tier: AiVisionTier): Boolean =
        packs[AiModelCatalog.visionPackForTier(tier)]?.isReady == true

    fun areAllEnabledReady(
        visionTier: AiVisionTier,
        facePetEnabled: Boolean,
        flagshipPetEnabled: Boolean,
        ocrEnabled: Boolean,
        semanticEnabled: Boolean
    ): Boolean {
        var anyEnabled = false
        if (facePetEnabled) {
            anyEnabled = true
            if (!isTierReady(visionTier)) return false
            if (flagshipPetEnabled && !hasFlagshipPetReid) return false
        }
        if (ocrEnabled) {
            anyEnabled = true
            if (!hasOcr) return false
        }
        if (semanticEnabled) {
            anyEnabled = true
            if (!hasSemantic) return false
        }
        return anyEnabled
    }
}

/**
 * Manages on-device AI model packs inside app private storage (`filesDir/ai_models/`).
 * Supports HTTP Range resumable downloads with SHA-256 verification and local `.zip` SAF imports.
 */
class AiModelManager(
    private val context: Context,
    private val appSettings: AppSettings
) {
    private val modelsRoot: File = File(context.filesDir, "ai_models").apply {
        mkdirs()
        File(this, ".nomedia").let { if (!it.exists()) runCatching { it.createNewFile() } }
    }

    private val mutex = Mutex()
    private val activeJobs = mutableMapOf<AiModelPackId, Job>()
    private val isBulkDownloading = AtomicBoolean(false)
    private val cancelBulkRequested = AtomicBoolean(false)

    private val _state = MutableStateFlow(buildSnapshot())
    val state: StateFlow<AiModelsUiState> = _state.asStateFlow()

    fun modelFile(spec: AiModelFileSpec): File = File(modelsRoot, spec.localRelativePath)

    fun isPackReady(packId: AiModelPackId): Boolean =
        AiModelCatalog.filesForPack(packId).all { spec ->
            val f = modelFile(spec)
            f.exists() && f.length() == spec.sizeBytes
        }

    fun requiredEnabledPackIds(): List<AiModelPackId> = buildList {
        if (appSettings.edgeAiFacePetEnabled.value) {
            add(AiModelCatalog.visionPackForTier(appSettings.edgeAiVisionTier.value))
            if (appSettings.edgeAiFlagshipPetEnabled.value) {
                add(AiModelPackId.VISION_FLAGSHIP_PET)
            }
        }
        if (appSettings.edgeAiOcrEnabled.value) {
            add(AiModelPackId.OCR_CH_EN)
        }
        if (appSettings.edgeAiSemanticEnabled.value) {
            add(AiModelPackId.SEMANTIC_SIGLIP2)
        }
    }

    fun areAllEnabledModelsReady(): Boolean {
        val required = requiredEnabledPackIds()
        return required.isNotEmpty() && required.all { isPackReady(it) }
    }

    fun scheduleIndexingIfAllEnabledReady() {
        if (!appSettings.edgeAiEnabled.value) return
        if (isBulkDownloading.get() || _state.value.isAnyDownloading) return
        if (!areAllEnabledModelsReady()) return
        Log.i(TAG, "All enabled AI models are ready; scheduling incremental indexing")
        AiIndexScheduler.scheduleIncremental(context, appSettings)
    }

    fun refreshSnapshot() {
        _state.value = buildSnapshot()
    }

    fun startDownloadPack(packId: AiModelPackId) {
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            val res = downloadPack(packId)
            if (res.isSuccess) {
                scheduleIndexingIfAllEnabledReady()
            }
        }
    }

    fun startDownloadAllMissing() {
        if (!isBulkDownloading.compareAndSet(false, true)) return
        cancelBulkRequested.set(false)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            try {
                val targets = requiredEnabledPackIds()
                for (packId in targets) {
                    if (cancelBulkRequested.get()) break
                    if (!isPackReady(packId)) {
                        downloadPack(packId)
                    }
                    if (cancelBulkRequested.get()) break
                }
            } finally {
                isBulkDownloading.set(false)
                refreshSnapshot()
            }
            if (!cancelBulkRequested.get()) {
                scheduleIndexingIfAllEnabledReady()
            }
        }
    }

    suspend fun downloadPack(packId: AiModelPackId): Result<Unit> = coroutineScope {
        val job = mutex.withLock {
            if (activeJobs[packId]?.isActive == true) {
                return@coroutineScope Result.success(Unit)
            }
            val currentJob = launch(Dispatchers.IO) {
                try {
                    runPackDownload(packId)
                } finally {
                    mutex.withLock { activeJobs.remove(packId) }
                    refreshSnapshot()
                }
            }
            activeJobs[packId] = currentJob
            currentJob
        }
        job.join()
        val err = _state.value.packs[packId]?.errorMessage
        if (err == null && isPackReady(packId)) Result.success(Unit) else Result.failure(Exception(err ?: "下载未完成"))
    }

    private suspend fun cancelDownloadAndJoin(packId: AiModelPackId) {
        val job = mutex.withLock {
            activeJobs.remove(packId)
        }
        job?.cancelAndJoin()
        refreshSnapshot()
    }

    fun cancelDownload(packId: AiModelPackId) {
        cancelBulkRequested.set(true)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            cancelDownloadAndJoin(packId)
        }
    }

    suspend fun deletePack(packId: AiModelPackId) = withContext(Dispatchers.IO) {
        cancelDownloadAndJoin(packId)
        val otherReadyPacks = AiModelPackId.entries.filter { it != packId && isPackReady(it) }.toSet()
        for (spec in AiModelCatalog.filesForPack(packId)) {
            val f = modelFile(spec)
            val part = File(f.parentFile, "${f.name}.part")
            runCatching { part.delete() }
            val usedElsewhere = spec.packIds.any { it in otherReadyPacks }
            if (!usedElsewhere) {
                runCatching { f.delete() }
            }
        }
        refreshSnapshot()
    }

    suspend fun importLocalZip(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val byFileName = AiModelCatalog.allFiles.associateBy { File(it.localRelativePath).name }
            var importedCount = 0
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.failure(Exception("无法读取所选压缩包"))

            ZipInputStream(stream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val baseName = File(entry.name).name
                        val spec = byFileName[baseName]
                        if (spec != null) {
                            val target = modelFile(spec)
                            target.parentFile?.mkdirs()
                            val part = File(target.parentFile, "${target.name}.part")
                            val copiedBytes = FileOutputStream(part).use { out ->
                                copyWithLimit(zis, out, spec.sizeBytes)
                            }
                            if (copiedBytes == spec.sizeBytes && sha256Of(part).equals(spec.sha256, ignoreCase = true)) {
                                if (target.exists()) target.delete()
                                if (!part.renameTo(target)) {
                                    part.copyTo(target, overwrite = true)
                                    part.delete()
                                }
                                importedCount++
                            } else {
                                if (copiedBytes < 0L) {
                                    Log.w(TAG, "Aborted oversized zip entry (possible zip bomb) for $baseName (limit=${spec.sizeBytes})")
                                } else {
                                    Log.w(TAG, "Imported file checksum/size mismatch for $baseName")
                                }
                                part.delete()
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            refreshSnapshot()
            if (importedCount == 0) {
                Result.failure(Exception("压缩包中未匹配到校验通过的 AI 模型文件"))
            } else {
                scheduleIndexingIfAllEnabledReady()
                Result.success(importedCount)
            }
        } catch (e: Exception) {
            Log.w(TAG, "importLocalZip failed", e)
            Result.failure(e)
        }
    }

    private suspend fun runPackDownload(packId: AiModelPackId) = coroutineScope {
        val specs = AiModelCatalog.filesForPack(packId)
        val totalBytes = specs.sumOf { it.sizeBytes }
        val mirrorBase = appSettings.effectiveEdgeAiMirrorBaseUrl()

        var accumulatedDone = specs.sumOf { s ->
            val f = modelFile(s)
            if (f.exists() && f.length() == s.sizeBytes) s.sizeBytes else 0L
        }
        updatePackProgress(packId, isDownloading = true, downloaded = accumulatedDone, total = totalBytes, fileLabel = null, error = null)

        try {
            for (spec in specs) {
                if (!isActive) throw CancellationException()
                val target = modelFile(spec)
                if (target.exists() && target.length() == spec.sizeBytes) {
                    continue
                }
                target.parentFile?.mkdirs()
                val part = File(target.parentFile, "${target.name}.part")
                val existingBytes = if (part.exists()) part.length() else 0L
                if (existingBytes > spec.sizeBytes) {
                    part.delete()
                }
                val startOffset = if (part.exists()) part.length() else 0L
                val urlStr = spec.downloadUrl(mirrorBase)
                Log.i(TAG, "Downloading ${spec.id} from $urlStr (resume offset=$startOffset)")

                downloadFileWithResume(
                    urlStr = urlStr,
                    destPart = part,
                    startOffset = startOffset,
                    expectedTotal = spec.sizeBytes
                ) { fileBytes ->
                    val finishedOther = specs.sumOf { other ->
                        if (other.id == spec.id) 0L
                        else {
                            val f = modelFile(other)
                            if (f.exists() && f.length() == other.sizeBytes) other.sizeBytes else 0L
                        }
                    }
                    updatePackProgress(
                        packId = packId,
                        isDownloading = true,
                        downloaded = (finishedOther + fileBytes).coerceAtMost(totalBytes),
                        total = totalBytes,
                        fileLabel = spec.id,
                        error = null
                    )
                }

                if (part.length() != spec.sizeBytes) {
                    part.delete()
                    throw IllegalStateException("${spec.id} 文件大小不匹配 (${part.length()} != ${spec.sizeBytes})")
                }
                val digest = sha256Of(part)
                if (!digest.equals(spec.sha256, ignoreCase = true)) {
                    part.delete()
                    throw IllegalStateException("${spec.id} SHA-256 校验失败")
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                accumulatedDone = specs.sumOf { s ->
                    val f = modelFile(s)
                    if (f.exists() && f.length() == s.sizeBytes) s.sizeBytes else 0L
                }
            }
            updatePackProgress(packId, isDownloading = false, downloaded = totalBytes, total = totalBytes, fileLabel = null, error = null)
        } catch (ce: CancellationException) {
            updatePackProgress(packId, isDownloading = false, downloaded = accumulatedDone, total = totalBytes, fileLabel = null, error = null)
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "Download pack $packId failed: ${e.message}", e)
            updatePackProgress(
                packId = packId,
                isDownloading = false,
                downloaded = accumulatedDone,
                total = totalBytes,
                fileLabel = null,
                error = e.message ?: "下载失败"
            )
        }
    }

    internal suspend fun downloadFileWithResume(
        urlStr: String,
        destPart: File,
        startOffset: Long,
        expectedTotal: Long,
        onBytes: (Long) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        var resumeFrom = startOffset.coerceAtLeast(0L)
        val conn = AppleUrlPolicy.openValidatedConnection(
            initialUrl = urlStr,
            connectTimeoutMs = 20_000,
            readTimeoutMs = 30_000,
            userAgent = "AClouDroid-EdgeAI",
            maxRedirects = 5,
            allowUrl = { AppleUrlPolicy.isSafeModelDownloadUrl(it) },
            configure = { c ->
                if (resumeFrom > 0L) {
                    c.setRequestProperty("Range", "bytes=$resumeFrom-")
                }
            }
        )

        var sizeOverflow = false
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK && resumeFrom > 0L) {
                // Server ignored Range header; restart from 0 cleanly.
                resumeFrom = 0L
                destPart.delete()
            } else if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                throw IllegalStateException("HTTP $code")
            }

            val declaredLen = conn.contentLengthLong
            if (declaredLen > 0L && resumeFrom + declaredLen > expectedTotal) {
                destPart.delete()
                throw IllegalStateException("响应大小超出预期 (${resumeFrom + declaredLen} > $expectedTotal)")
            }

            var written = resumeFrom
            FileOutputStream(destPart, resumeFrom > 0L).use { fos ->
                conn.inputStream.use { input: InputStream ->
                    val buf = ByteArray(64 * 1024)
                    var lastReport = 0L
                    while (isActive) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        if (written + read > expectedTotal) {
                            sizeOverflow = true
                            break
                        }
                        fos.write(buf, 0, read)
                        written += read
                        val now = System.currentTimeMillis()
                        if (now - lastReport >= 150L || written >= expectedTotal) {
                            onBytes(written)
                            lastReport = now
                        }
                    }
                    if (!sizeOverflow && !isActive) throw CancellationException()
                }
            }
            if (sizeOverflow) {
                destPart.delete()
                throw IllegalStateException("下载大小超出预期上限 ($expectedTotal 字节)")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun updatePackProgress(
        packId: AiModelPackId,
        isDownloading: Boolean,
        downloaded: Long,
        total: Long,
        fileLabel: String?,
        error: String?
    ) {
        val current = _state.value
        val updatedPacks = current.packs.toMutableMap()
        updatedPacks[packId] = AiPackStatus(
            packId = packId,
            isReady = !isDownloading && error == null && isPackReady(packId),
            downloadedBytes = downloaded,
            totalBytes = total,
            isDownloading = isDownloading,
            currentFileLabel = fileLabel,
            errorMessage = error
        )
        _state.value = current.copy(
            packs = updatedPacks,
            totalStorageBytes = computeStorageBytes()
        )
    }

    private fun buildSnapshot(): AiModelsUiState {
        val map = AiModelPackId.entries.associateWith { packId ->
            val specs = AiModelCatalog.filesForPack(packId)
            val total = specs.sumOf { it.sizeBytes }
            val readyBytes = specs.sumOf { spec ->
                val f = modelFile(spec)
                val p = File(f.parentFile, "${f.name}.part")
                when {
                    f.exists() && f.length() == spec.sizeBytes -> spec.sizeBytes
                    p.exists() -> p.length().coerceAtMost(spec.sizeBytes)
                    else -> 0L
                }
            }
            val downloading = activeJobs[packId]?.isActive == true
            val existingErr = _state.valueOrNull()?.packs?.get(packId)?.errorMessage
            AiPackStatus(
                packId = packId,
                isReady = isPackReady(packId),
                downloadedBytes = readyBytes,
                totalBytes = total,
                isDownloading = downloading,
                errorMessage = existingErr
            )
        }
        return AiModelsUiState(packs = map, totalStorageBytes = computeStorageBytes())
    }

    private fun StateFlow<AiModelsUiState>?.valueOrNull(): AiModelsUiState? = try {
        this?.value
    } catch (_: Exception) {
        null
    }

    private fun computeStorageBytes(): Long {
        var total = 0L
        modelsRoot.walkTopDown().forEach { f ->
            if (f.isFile && f.name != ".nomedia") total += f.length()
        }
        return total
    }

    companion object {
        private const val TAG = "AiModelManager"

        /**
         * Copies at most [maxBytes] from [input] to [output].
         * Returns total bytes copied, or `-1L` immediately if the stream exceeds [maxBytes].
         */
        internal fun copyWithLimit(
            input: InputStream,
            output: java.io.OutputStream,
            maxBytes: Long
        ): Long {
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    return -1L
                }
                output.write(buffer, 0, read)
            }
            return total
        }

        fun sha256Of(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { fis ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
