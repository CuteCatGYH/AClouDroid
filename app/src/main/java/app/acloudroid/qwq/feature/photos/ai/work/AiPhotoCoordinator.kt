package app.acloudroid.qwq.feature.photos.ai.work

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.room.withTransaction
import app.acloudroid.qwq.data.session.SessionManager
import app.acloudroid.qwq.data.settings.AppSettings
import app.acloudroid.qwq.feature.photos.ai.cluster.AiPersonClusterer
import app.acloudroid.qwq.feature.photos.ai.cluster.ClusterMatchingEngine
import app.acloudroid.qwq.feature.photos.ai.engine.AiSessionPool
import app.acloudroid.qwq.feature.photos.ai.engine.BitmapAiUtils
import app.acloudroid.qwq.feature.photos.ai.engine.DinoV2Engine
import app.acloudroid.qwq.feature.photos.ai.engine.FacePipelineEngine
import app.acloudroid.qwq.feature.photos.ai.engine.PaddleOcrEngine
import app.acloudroid.qwq.feature.photos.ai.engine.PetPipelineEngine
import app.acloudroid.qwq.feature.photos.ai.engine.SigLip2Engine
import app.acloudroid.qwq.feature.photos.ai.model.AiModelManager
import app.acloudroid.qwq.feature.photos.ai.store.CompactVectorStore
import app.acloudroid.qwq.feature.photos.data.PhotoDatabase
import app.acloudroid.qwq.feature.photos.data.PhotoRepository
import app.acloudroid.qwq.feature.photos.data.UploadMediaClassifier
import app.acloudroid.qwq.feature.photos.data.db.AiIndexStatsRow
import app.acloudroid.qwq.feature.photos.data.db.PhotoAiFlags
import app.acloudroid.qwq.feature.photos.data.db.PhotoAiStateEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoDetectedFaceEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoOcrTextEntity
import app.acloudroid.qwq.provider.ICloudMediaProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class AiIndexingStage {
    IDLE,
    SYNCING_SCREENSHOTS,
    SEEDING_CLOUD_PEOPLE,
    ANALYZING_PHOTOS
}

data class AiIndexingProgress(
    val isRunning: Boolean = false,
    val processedInRun: Int = 0,
    val totalPendingAtStart: Int = 0,
    val alreadyIndexedAtStart: Int = 0,
    val visibleTotal: Int = 0,
    val pausedThermal: Boolean = false,
    val stage: AiIndexingStage = AiIndexingStage.IDLE,
    val stageDone: Int = 0,
    val stageTotal: Int = 0,
    val lastMessage: String? = null
) {
    val cumulativeTotal: Int
        get() = if (visibleTotal > 0) visibleTotal else totalPendingAtStart.coerceAtLeast(1)

    val cumulativeDone: Int
        get() = (alreadyIndexedAtStart + processedInRun).coerceIn(0, cumulativeTotal)

    fun formatRunningText(context: Context): String = when (stage) {
        AiIndexingStage.SYNCING_SCREENSHOTS -> if (stageDone > 0) {
            context.getString(app.acloudroid.qwq.R.string.ai_stage_syncing_screenshots_count, stageDone)
        } else {
            context.getString(app.acloudroid.qwq.R.string.ai_stage_syncing_screenshots)
        }
        AiIndexingStage.SEEDING_CLOUD_PEOPLE -> if (stageTotal > 0) {
            context.getString(app.acloudroid.qwq.R.string.ai_stage_seeding_cloud_people_progress, stageDone, stageTotal)
        } else {
            context.getString(app.acloudroid.qwq.R.string.ai_stage_seeding_cloud_people)
        }
        AiIndexingStage.ANALYZING_PHOTOS, AiIndexingStage.IDLE -> context.getString(
            app.acloudroid.qwq.R.string.settings_item_edge_ai_index_running,
            cumulativeDone,
            cumulativeTotal
        )
    }
}

enum class AiIndexPassOutcome {
    COMPLETED,
    PAUSED_THERMAL,
    PAUSED_CONSTRAINTS,
    PAUSED_TIME_BUDGET,
    ABORTED_OR_DISABLED,
    NO_MODELS_READY
}

/**
 * App-scoped coordinator owning all on-device AI engines, model downloads, incremental indexing,
 * hybrid vector + OCR query execution, and person correction operations.
 */
class AiPhotoCoordinator(
    private val context: Context,
    private val database: PhotoDatabase,
    private val photoRepository: PhotoRepository,
    private val sessionManager: SessionManager,
    private val appSettings: AppSettings
) {
    private val aiDao = database.photoAiDao()
    private val collectionDao = database.photoCollectionDao()

    val modelManager = AiModelManager(context, appSettings)
    val sessionPool = AiSessionPool(modelManager)
    private val vectorFile = File(File(context.filesDir, "ai_index").apply {
        mkdirs()
        File(this, ".nomedia").let { if (!it.exists()) runCatching { it.createNewFile() } }
    }, "siglip_v1.vec")
    val vectorStore = CompactVectorStore(vectorFile)

    val sigLip2Engine = SigLip2Engine(modelManager, sessionPool)
    val dinoV2Engine = DinoV2Engine(sessionPool)
    val faceEngine = FacePipelineEngine(sessionPool)
    val petEngine = PetPipelineEngine(sessionPool, sigLip2Engine, dinoV2Engine)
    val ocrEngine = PaddleOcrEngine(sessionPool)
    private val imageProvider = AiInputImageProvider(context, photoRepository, sessionManager)

    fun activeVisionConfig(): AiPersonClusterer.ActiveVisionConfig {
        val packs = modelManager.state.value
        val useDino = appSettings.edgeAiFlagshipPetEnabled.value && packs.hasFlagshipPetReid
        return AiPersonClusterer.ActiveVisionConfig(
            tier = appSettings.edgeAiVisionTier.value,
            useDinoV2Pets = useDino
        )
    }

    val clusterer = AiPersonClusterer(
        context = context,
        database = database,
        ensureFreshFaceCrops = { photoRepository.ensureFaceCropUrlsFresh() },
        faceEngine = faceEngine,
        sigLip2Engine = sigLip2Engine,
        petEngine = petEngine,
        dinoV2Engine = dinoV2Engine,
        activeConfigProvider = { activeVisionConfig() },
        onDemandDetectFacesForAsset = { assetId, cfg -> detectAndPersistFacesOnDemand(assetId, cfg) },
        refineAssetFacesWithOriginal = { assetId, targets, cfg -> refineAssetFacesWithOriginal(assetId, targets, cfg) },
        generateCoverAvatarFromAsset = { personId, assetId, bbox -> generatePersonCoverAvatar(personId, assetId, bbox) },
        onDataChanged = { notifyMediaCatalogChanged() }
    )

    /**
     * Loads the full original image for [assetId] and crops a crisp 512x512 square portrait avatar
     * centered on [preferredBboxJson] (expanded 1.7x to include hair/chin/shoulders like iOS/Google
     * Photos), falling back to a centered square crop when no face box is available.
     */
    suspend fun generatePersonCoverAvatar(
        personId: String,
        assetId: String,
        preferredBboxJson: String?
    ): String? = withContext(Dispatchers.IO) {
        val asset = photoRepository.getPhotosByIds(listOf(assetId)).firstOrNull() ?: return@withContext null
        val bmp = imageProvider.loadOriginalBitmapForAi(asset) ?: return@withContext null
        try {
            val w = bmp.width.coerceAtLeast(1)
            val h = bmp.height.coerceAtLeast(1)
            val box = preferredBboxJson?.let { parseBboxJson(it) }
            val (cropX, cropY, cropSide) = if (box != null) {
                val bx1 = (box[0].coerceIn(0f, 1f)) * w
                val by1 = (box[1].coerceIn(0f, 1f)) * h
                val bx2 = (box[2].coerceIn(0f, 1f)) * w
                val by2 = (box[3].coerceIn(0f, 1f)) * h
                val bw = (bx2 - bx1).coerceAtLeast(1f)
                val bh = (by2 - by1).coerceAtLeast(1f)
                val cx = (bx1 + bx2) * 0.5f
                // Shift slightly upward so top of hair isn't clipped.
                val cy = (by1 + by2) * 0.5f - bh * 0.06f
                val side = (maxOf(bw, bh) * 1.75f).toInt().coerceIn(64, minOf(w, h))
                val x = (cx - side * 0.5f).toInt().coerceIn(0, (w - side).coerceAtLeast(0))
                val y = (cy - side * 0.5f).toInt().coerceIn(0, (h - side).coerceAtLeast(0))
                Triple(x, y, side)
            } else {
                val side = minOf(w, h)
                Triple((w - side) / 2, (h - side) / 2, side)
            }

            val cropped = android.graphics.Bitmap.createBitmap(bmp, cropX, cropY, cropSide, cropSide)
            val targetSize = minOf(512, cropSide)
            val scaled = if (cropSide > targetSize) {
                android.graphics.Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
            } else {
                cropped
            }
            try {
                val avatarsDir = File(context.filesDir, "ai_avatars").apply { mkdirs() }
                val safePid = personId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                val outFile = File(avatarsDir, "cover_${safePid}_${System.currentTimeMillis()}.jpg")
                java.io.FileOutputStream(outFile).use { out ->
                    scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
                }
                outFile.absolutePath
            } finally {
                if (scaled !== cropped && !scaled.isRecycled) scaled.recycle()
                if (!cropped.isRecycled) cropped.recycle()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed generating custom cover for person=$personId asset=$assetId: ${e.message}")
            null
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    /**
     * Downloads the full original photo for [assetId], re-runs face/pet detection + alignment +
     * embedding, and upgrades each matching target face in [targetFaces] with the sharper original
     * crop avatar and embedding (tagged with `"src":"orig"` in `bboxJson`).
     */
    suspend fun refineAssetFacesWithOriginal(
        assetId: String,
        targetFaces: List<PhotoDetectedFaceEntity>,
        config: AiPersonClusterer.ActiveVisionConfig = activeVisionConfig()
    ): Map<String, PhotoDetectedFaceEntity> = withContext(Dispatchers.IO) {
        if (targetFaces.isEmpty()) return@withContext emptyMap()
        modelManager.refreshSnapshot()
        val packs = modelManager.state.value
        if (!packs.isTierReady(config.tier)) return@withContext emptyMap()

        val asset = photoRepository.getPhotosByIds(listOf(assetId)).firstOrNull()
            ?: return@withContext emptyMap()
        val bitmap = imageProvider.loadOriginalBitmapForAi(asset)
            ?: return@withContext emptyMap()

        try {
            val needHumans = targetFaces.any { it.subjectKind == PhotoAiFlags.SUBJECT_HUMAN }
            val needPets = targetFaces.any { it.subjectKind == PhotoAiFlags.SUBJECT_PET } &&
                (config.useDinoV2Pets || packs.hasSemantic)

            val humans = if (needHumans) faceEngine.detectAndEmbedFaces(bitmap, config.tier) else emptyList()
            val pets = if (needPets) {
                petEngine.detectAndEmbedPets(
                    sourceBitmap = bitmap,
                    tier = config.tier,
                    useDinoV2 = config.useDinoV2Pets
                )
            } else {
                emptyList()
            }

            val result = mutableMapOf<String, PhotoDetectedFaceEntity>()
            val avatarReplacements = mutableListOf<Pair<String, String>>()
            val usedHumanIdx = mutableSetOf<Int>()
            val usedPetIdx = mutableSetOf<Int>()

            try {
                for (target in targetFaces) {
                    val targetBox = parseBboxJson(target.bboxJson)
                    if (target.subjectKind == PhotoAiFlags.SUBJECT_HUMAN && humans.isNotEmpty()) {
                        var bestIdx = -1
                        var bestIou = -1f
                        if (targetFaces.count { it.subjectKind == PhotoAiFlags.SUBJECT_HUMAN } == 1 && humans.size == 1) {
                            bestIdx = 0
                        } else if (targetBox != null) {
                            humans.forEachIndexed { idx, h ->
                                if (idx in usedHumanIdx) return@forEachIndexed
                                val iou = BitmapAiUtils.iou(
                                    targetBox[0], targetBox[1], targetBox[2], targetBox[3],
                                    h.x1Norm, h.y1Norm, h.x2Norm, h.y2Norm
                                )
                                if (iou >= 0.25f && iou > bestIou) {
                                    bestIou = iou
                                    bestIdx = idx
                                }
                            }
                        }
                        if (bestIdx >= 0) {
                            usedHumanIdx += bestIdx
                            val h = humans[bestIdx]
                            val newAvatarPath = clusterer.saveAvatarBitmap(target.faceId, h.alignedAvatar)
                            val oldAv = target.avatarPath?.takeIf { it.isNotBlank() }
                            if (oldAv != null && !newAvatarPath.isNullOrBlank() && oldAv != newAvatarPath) {
                                avatarReplacements += oldAv to newAvatarPath
                            }
                            result[target.faceId] = target.copy(
                                bboxJson = formatBboxJson(h.x1Norm, h.y1Norm, h.x2Norm, h.y2Norm, h.frontalScore, isOriginal = true),
                                qualityScore = h.qualityScore,
                                embeddingBlob = ClusterMatchingEngine.floatsToBytes(h.embedding),
                                avatarPath = newAvatarPath ?: target.avatarPath,
                                modelVersion = config.humanModelVer
                            )
                        }
                    } else if (target.subjectKind == PhotoAiFlags.SUBJECT_PET && pets.isNotEmpty()) {
                        var bestIdx = -1
                        var bestIou = -1f
                        if (targetFaces.count { it.subjectKind == PhotoAiFlags.SUBJECT_PET } == 1 && pets.size == 1) {
                            bestIdx = 0
                        } else if (targetBox != null) {
                            pets.forEachIndexed { idx, p ->
                                if (idx in usedPetIdx) return@forEachIndexed
                                val iou = BitmapAiUtils.iou(
                                    targetBox[0], targetBox[1], targetBox[2], targetBox[3],
                                    p.x1Norm, p.y1Norm, p.x2Norm, p.y2Norm
                                )
                                if (iou >= 0.25f && iou > bestIou) {
                                    bestIou = iou
                                    bestIdx = idx
                                }
                            }
                        }
                        if (bestIdx >= 0) {
                            usedPetIdx += bestIdx
                            val p = pets[bestIdx]
                            val newAvatarPath = clusterer.saveAvatarBitmap(target.faceId, p.cropAvatar)
                            val oldAv = target.avatarPath?.takeIf { it.isNotBlank() }
                            if (oldAv != null && !newAvatarPath.isNullOrBlank() && oldAv != newAvatarPath) {
                                avatarReplacements += oldAv to newAvatarPath
                            }
                            result[target.faceId] = target.copy(
                                bboxJson = formatBboxJson(p.x1Norm, p.y1Norm, p.x2Norm, p.y2Norm, isOriginal = true),
                                qualityScore = p.score,
                                embeddingBlob = ClusterMatchingEngine.floatsToBytes(p.embedding),
                                avatarPath = newAvatarPath ?: target.avatarPath,
                                modelVersion = config.petModelVer
                            )
                        }
                    }
                }
            } finally {
                humans.forEach { if (!it.alignedAvatar.isRecycled) it.alignedAvatar.recycle() }
                pets.forEach { if (!it.cropAvatar.isRecycled) it.cropAvatar.recycle() }
            }

            if (avatarReplacements.isNotEmpty()) {
                database.withTransaction {
                    for ((oldAv, newAv) in avatarReplacements) {
                        collectionDao.replacePersonLocalAvatarPath(oldAv, newAv)
                    }
                }
            }
            result
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    /**
     * Runs immediate on-demand face/pet detection from the full original image for a single
     * user-selected reference photo (even if not yet indexed or skipped as a screenshot).
     */
    suspend fun detectAndPersistFacesOnDemand(
        assetId: String,
        config: AiPersonClusterer.ActiveVisionConfig = activeVisionConfig()
    ): List<PhotoDetectedFaceEntity> = withContext(Dispatchers.IO) {
        modelManager.refreshSnapshot()
        val packs = modelManager.state.value
        if (!packs.isTierReady(config.tier)) return@withContext emptyList()

        val asset = photoRepository.getPhotosByIds(listOf(assetId)).firstOrNull()
            ?: return@withContext emptyList()
        val bitmap = imageProvider.loadOriginalBitmapForAi(asset)
            ?: return@withContext emptyList()

        try {
            val oldFaces = aiDao.getFacesForAsset(asset.id)
            val oldLockedHumans = oldFaces.filter {
                it.subjectKind == PhotoAiFlags.SUBJECT_HUMAN &&
                    PhotoAiFlags.isAssignmentPinned(it.manualOverride) &&
                    !it.assignedPersonId.isNullOrBlank()
            }
            val oldLockedPets = oldFaces.filter {
                it.subjectKind == PhotoAiFlags.SUBJECT_PET &&
                    PhotoAiFlags.isAssignmentPinned(it.manualOverride) &&
                    !it.assignedPersonId.isNullOrBlank()
            }

            val assetFaces = mutableListOf<PhotoDetectedFaceEntity>()
            val avatarReplacements = mutableListOf<Pair<String, String>>()
            val now = System.currentTimeMillis()

            val humans = faceEngine.detectAndEmbedFaces(bitmap, config.tier)
            for (h in humans) {
                val bbox = formatBboxJson(h.x1Norm, h.y1Norm, h.x2Norm, h.y2Norm, h.frontalScore, isOriginal = true)
                val inherited = findMatchingLockedFace(
                    x1 = h.x1Norm,
                    y1 = h.y1Norm,
                    x2 = h.x2Norm,
                    y2 = h.y2Norm,
                    newCount = humans.size,
                    oldLocked = oldLockedHumans
                )
                val oldAvatarMatch = inherited ?: findMatchingLockedFace(
                    x1 = h.x1Norm,
                    y1 = h.y1Norm,
                    x2 = h.x2Norm,
                    y2 = h.y2Norm,
                    newCount = humans.size,
                    oldLocked = oldFaces.filter { it.subjectKind == PhotoAiFlags.SUBJECT_HUMAN }
                )
                val faceId = UUID.randomUUID().toString()
                val avatarPath = clusterer.saveAvatarBitmap(faceId, h.alignedAvatar)
                h.alignedAvatar.recycle()
                val oldAvatarPath = oldAvatarMatch?.avatarPath?.takeIf { it.isNotBlank() }
                if (oldAvatarPath != null && !avatarPath.isNullOrBlank()) {
                    avatarReplacements += oldAvatarPath to avatarPath
                }
                assetFaces += PhotoDetectedFaceEntity(
                    faceId = faceId,
                    assetId = asset.id,
                    subjectKind = PhotoAiFlags.SUBJECT_HUMAN,
                    bboxJson = bbox,
                    qualityScore = h.qualityScore,
                    embeddingBlob = ClusterMatchingEngine.floatsToBytes(h.embedding),
                    avatarPath = avatarPath,
                    assignedPersonId = inherited?.assignedPersonId,
                    manualOverride = inherited?.manualOverride ?: PhotoAiFlags.MANUAL_AUTO,
                    rejectedPersonIds = inherited?.rejectedPersonIds.orEmpty(),
                    createdAt = now,
                    modelVersion = config.humanModelVer
                )
            }

            val canEmbedPets = config.useDinoV2Pets || packs.hasSemantic
            if (canEmbedPets) {
                val pets = petEngine.detectAndEmbedPets(
                    sourceBitmap = bitmap,
                    tier = config.tier,
                    useDinoV2 = config.useDinoV2Pets
                )
                for (p in pets) {
                    val bbox = formatBboxJson(p.x1Norm, p.y1Norm, p.x2Norm, p.y2Norm, isOriginal = true)
                    val inherited = findMatchingLockedFace(
                        x1 = p.x1Norm,
                        y1 = p.y1Norm,
                        x2 = p.x2Norm,
                        y2 = p.y2Norm,
                        newCount = pets.size,
                        oldLocked = oldLockedPets
                    )
                    val faceId = UUID.randomUUID().toString()
                    val avatarPath = clusterer.saveAvatarBitmap(faceId, p.cropAvatar)
                    p.cropAvatar.recycle()
                    val oldPetAvatarPath = inherited?.avatarPath?.takeIf { it.isNotBlank() }
                    if (oldPetAvatarPath != null && !avatarPath.isNullOrBlank()) {
                        avatarReplacements += oldPetAvatarPath to avatarPath
                    }
                    assetFaces += PhotoDetectedFaceEntity(
                        faceId = faceId,
                        assetId = asset.id,
                        subjectKind = PhotoAiFlags.SUBJECT_PET,
                        bboxJson = bbox,
                        qualityScore = p.score,
                        embeddingBlob = ClusterMatchingEngine.floatsToBytes(p.embedding),
                        avatarPath = avatarPath,
                        assignedPersonId = inherited?.assignedPersonId,
                        manualOverride = inherited?.manualOverride ?: PhotoAiFlags.MANUAL_AUTO,
                        rejectedPersonIds = inherited?.rejectedPersonIds.orEmpty(),
                        createdAt = now,
                        modelVersion = config.petModelVer
                    )
                }
            }

            if (assetFaces.isNotEmpty()) {
                database.withTransaction {
                    aiDao.deleteAllFacesForAsset(asset.id)
                    aiDao.upsertDetectedFaces(assetFaces)
                    for ((oldAv, newAv) in avatarReplacements) {
                        collectionDao.replacePersonLocalAvatarPath(oldAv, newAv)
                    }
                }
                val newAvatarPaths = assetFaces.mapNotNull { it.avatarPath }.toSet()
                for (oldFace in oldFaces) {
                    val oldPath = oldFace.avatarPath?.takeIf { it.isNotBlank() } ?: continue
                    if (oldPath !in newAvatarPaths) {
                        runCatching { File(oldPath).delete() }
                    }
                }
            }
            assetFaces
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private val indexMutex = Mutex()
    private val _indexingProgress = MutableStateFlow(AiIndexingProgress())
    val indexingProgress: StateFlow<AiIndexingProgress> = _indexingProgress.asStateFlow()

    fun observeAiStats(): Flow<AiIndexStatsRow> = aiDao.observeAiIndexStats()

    fun isAiActiveAndReady(): Boolean =
        appSettings.edgeAiEnabled.value &&
            !modelManager.state.value.isAnyDownloading &&
            modelManager.areAllEnabledModelsReady()

    fun isSemanticReady(): Boolean =
        appSettings.edgeAiEnabled.value &&
            appSettings.edgeAiSemanticEnabled.value &&
            modelManager.state.value.hasSemantic

    /**
     * One-shot automatic upgrade path for users updating from older versions (before frontal-face
     * gating & anti-drift clustering):
     * 1) Immediately re-selects clean references (protecting each named local person's original
     *    avatar face) and rebuilds clusters to evict drifted photos/videos within ~1s.
     * 2) Enqueues background re-indexing (triggered by [FACE_PIPELINE_EPOCH] bump in `faceReqVer`)
     *    so every photo gets accurate 5-point `frontalScore`, followed by a final clean rebuild
     *    once re-indexing completes.
     */
    suspend fun runLegacyFaceClusterUpgradeIfNeeded(scheduleRescan: Boolean = true): Boolean {
        if (!appSettings.edgeAiEnabled.value || !appSettings.edgeAiFacePetEnabled.value) return false
        if (photoRepository.isWipeInProgress()) return false
        if (appSettings.edgeAiFaceClusterEpoch >= FACE_PIPELINE_EPOCH) return false

        val upgraded = indexMutex.withLock {
            if (appSettings.edgeAiFaceClusterEpoch >= FACE_PIPELINE_EPOCH) return@withLock false
            if (!appSettings.edgeAiEnabled.value || !appSettings.edgeAiFacePetEnabled.value) return@withLock false
            val existingCount = aiDao.countNonSeedDetectedFaces()
            if (existingCount <= 0) {
                appSettings.edgeAiFaceClusterEpoch = FACE_PIPELINE_EPOCH
                appSettings.edgeAiFaceRescanFinalizedEpoch = FACE_PIPELINE_EPOCH
                return@withLock false
            }
            modelManager.refreshSnapshot()
            val packs = modelManager.state.value
            val config = activeVisionConfig()
            val canEmbedPets = config.useDinoV2Pets || packs.hasSemantic
            Log.i(TAG, "Upgrading legacy face clusters to epoch=$FACE_PIPELINE_EPOCH (existingFaces=$existingCount)")
            clusterer.rebuildAllClusters(
                enableFace = true,
                enablePet = canEmbedPets,
                tier = config.tier,
                useDinoV2 = config.useDinoV2Pets
            )
            appSettings.edgeAiFaceClusterEpoch = FACE_PIPELINE_EPOCH
            true
        }
        if (upgraded && scheduleRescan) {
            AiIndexScheduler.scheduleIncremental(context, appSettings)
        }
        return upgraded
    }

    suspend fun runIncrementalIndexingPass(
        maxRunDurationMs: Long = Long.MAX_VALUE,
        enforceChargingWifi: Boolean = true
    ): AiIndexPassOutcome {
        val passStartedAtMs = android.os.SystemClock.elapsedRealtime()
        val shouldPauseForConstraints: () -> Boolean = {
            enforceChargingWifi && appSettings.edgeAiRequireChargingWifi.value && !areChargingAndWifiSatisfied()
        }
        if (shouldPauseForConstraints()) {
            Log.i(TAG, "Charging/Wi-Fi constraint not satisfied at pass start; pausing AI indexing")
            return AiIndexPassOutcome.PAUSED_CONSTRAINTS
        }
        runCatching { runLegacyFaceClusterUpgradeIfNeeded(scheduleRescan = false) }
        return indexMutex.withLock {
        if (!appSettings.edgeAiEnabled.value || photoRepository.isWipeInProgress()) {
            return@withLock AiIndexPassOutcome.ABORTED_OR_DISABLED
        }
        modelManager.refreshSnapshot()
        if (modelManager.state.value.isAnyDownloading || !modelManager.areAllEnabledModelsReady()) {
            Log.i(TAG, "Not all enabled AI models are downloaded yet; deferring indexing pass")
            return@withLock AiIndexPassOutcome.NO_MODELS_READY
        }
        val packs = modelManager.state.value
        val config = activeVisionConfig()
        val doSemantic = appSettings.edgeAiSemanticEnabled.value && packs.hasSemantic
        val doFacePet = appSettings.edgeAiFacePetEnabled.value && packs.isTierReady(config.tier)
        val doOcr = appSettings.edgeAiOcrEnabled.value && packs.hasOcr

        val requiredFlags = (if (doSemantic) PhotoAiFlags.SEMANTIC else 0) or
            (if (doFacePet) PhotoAiFlags.FACE_PET else 0) or
            (if (doOcr) PhotoAiFlags.OCR else 0)
        if (requiredFlags == 0) {
            return@withLock AiIndexPassOutcome.NO_MODELS_READY
        }

        val skipScreenshots = appSettings.edgeAiSkipScreenshots.value
        val canEmbedPets = doFacePet && (config.useDinoV2Pets || packs.hasSemantic)
        val visionReqVer = if (doSemantic) MODEL_VER_VISION else 0
        val faceReqVer = if (doFacePet) {
            FACE_PIPELINE_EPOCH * 1000 + config.humanModelVer * 10 + config.petModelVer + (if (skipScreenshots) 0 else 100)
        } else {
            0
        }
        val ocrReqVer = if (doOcr) MODEL_VER_OCR else 0

        val visibleTotal = aiDao.countVisibleAssets()
        val statsBefore = aiDao.countPendingAssetsForAi(
            requiredFlags, visionReqVer, faceReqVer, ocrReqVer
        )
        if (statsBefore == 0) {
            if (doFacePet) {
                runCatching {
                    clusterer.upgradeAllNamedReferencesToOriginalIfNeeded(
                        config = config,
                        shouldPause = {
                            !appSettings.edgeAiEnabled.value || isThermalThrottled() || shouldPauseForConstraints()
                        }
                    )
                }
            }
            if (doFacePet && appSettings.edgeAiFaceRescanFinalizedEpoch < FACE_PIPELINE_EPOCH) {
                Log.i(TAG, "Finalizing post-rescan frontal reference rebuild for epoch=$FACE_PIPELINE_EPOCH")
                clusterer.rebuildAllClusters(
                    enableFace = true,
                    enablePet = canEmbedPets,
                    tier = config.tier,
                    useDinoV2 = config.useDinoV2Pets
                )
                appSettings.edgeAiFaceRescanFinalizedEpoch = FACE_PIPELINE_EPOCH
            }
            _indexingProgress.value = AiIndexingProgress(
                isRunning = false,
                alreadyIndexedAtStart = visibleTotal,
                visibleTotal = visibleTotal
            )
            return@withLock AiIndexPassOutcome.COMPLETED
        }
        val alreadyDone = (visibleTotal - statsBefore).coerceAtLeast(0)

        _indexingProgress.value = AiIndexingProgress(
            isRunning = true,
            processedInRun = 0,
            totalPendingAtStart = statsBefore,
            alreadyIndexedAtStart = alreadyDone,
            visibleTotal = visibleTotal,
            pausedThermal = false,
            stage = AiIndexingStage.ANALYZING_PHOTOS
        )

        var processed = 0
        var nextSlot = (aiDao.getMaxVectorSlot() ?: -1) + 1
        val screenshotAssetIds = if (doFacePet && skipScreenshots) {
            collectionDao.getAssetIdsInAlbum("__SMART_SCREENSHOT").toMutableSet()
        } else {
            mutableSetOf()
        }
        var didRefreshScreenshotHead = false
        try {
            if (doFacePet) {
                clusterer.seedCloudAnchorsIfNeeded(
                    enableFace = true,
                    enablePet = canEmbedPets,
                    tier = config.tier,
                    useDinoV2 = config.useDinoV2Pets,
                    onProgress = { done, total ->
                        _indexingProgress.value = _indexingProgress.value.copy(
                            stage = AiIndexingStage.SEEDING_CLOUD_PEOPLE,
                            stageDone = done,
                            stageTotal = total
                        )
                    }
                )
                // Silently upgrade any legacy thumbnail-cropped references for all named people
                // to full-original crops in the background before scanning further batches.
                runCatching {
                    clusterer.upgradeAllNamedReferencesToOriginalIfNeeded(
                        config = config,
                        shouldPause = {
                            !appSettings.edgeAiEnabled.value || isThermalThrottled() || shouldPauseForConstraints()
                        }
                    )
                }
            }

            while (true) {
                currentCoroutineContext().ensureActive()
                if (!appSettings.edgeAiEnabled.value || photoRepository.isWipeInProgress()) {
                    return@withLock AiIndexPassOutcome.ABORTED_OR_DISABLED
                }
                if (shouldPauseForConstraints()) {
                    Log.i(TAG, "Charging/Wi-Fi constraint lost; pausing AI indexing pass")
                    _indexingProgress.value = _indexingProgress.value.copy(
                        isRunning = false,
                        stage = AiIndexingStage.IDLE
                    )
                    return@withLock AiIndexPassOutcome.PAUSED_CONSTRAINTS
                }
                if (isThermalThrottled()) {
                    Log.w(TAG, "Thermal status >= SEVERE; pausing AI indexing pass")
                    _indexingProgress.value = _indexingProgress.value.copy(
                        isRunning = false,
                        pausedThermal = true,
                        stage = AiIndexingStage.IDLE
                    )
                    return@withLock AiIndexPassOutcome.PAUSED_THERMAL
                }
                if (maxRunDurationMs < Long.MAX_VALUE &&
                    android.os.SystemClock.elapsedRealtime() - passStartedAtMs >= maxRunDurationMs
                ) {
                    Log.i(TAG, "AI indexing pass reached time budget (${maxRunDurationMs / 60_000L}m); yielding")
                    return@withLock AiIndexPassOutcome.PAUSED_TIME_BUDGET
                }

                val batch = aiDao.getPendingAssetsForAi(
                    requiredFlags = requiredFlags,
                    visionVer = visionReqVer,
                    faceVer = faceReqVer,
                    ocrVer = ocrReqVer,
                    limit = BATCH_SIZE
                )
                if (batch.isEmpty()) break

                // Demand-driven screenshot sync: fetch only the newest CloudKit SCREENSHOT pages
                // needed to cover this batch's oldest photo date (1–2 pages ~1.5s instead of 82s upfront).
                if (doFacePet && skipScreenshots) {
                    val batchOldestDate = batch.minOfOrNull { it.assetDate }
                    val synced = runCatching {
                        photoRepository.syncScreenshotAssetIdsForAi(
                            coverDownToAssetDateMs = batchOldestDate,
                            refreshHeadIfComplete = !didRefreshScreenshotHead,
                            onPageProgress = { cached ->
                                _indexingProgress.value = _indexingProgress.value.copy(
                                    stage = AiIndexingStage.SYNCING_SCREENSHOTS,
                                    stageDone = cached,
                                    stageTotal = 0
                                )
                            }
                        ).getOrNull()
                    }.getOrNull()
                    didRefreshScreenshotHead = true
                    if (synced != null) {
                        screenshotAssetIds.clear()
                        screenshotAssetIds.addAll(synced)
                    }
                }
                if (_indexingProgress.value.stage != AiIndexingStage.ANALYZING_PHOTOS) {
                    _indexingProgress.value = _indexingProgress.value.copy(
                        stage = AiIndexingStage.ANALYZING_PHOTOS,
                        stageDone = 0,
                        stageTotal = 0
                    )
                }

                val refreshedUrls = imageProvider.prefetchUrlsIfMissingFromCache(batch)
                val newFacesBatch = mutableListOf<PhotoDetectedFaceEntity>()
                var cleanedStaleLinks = false

                for (asset in batch) {
                    currentCoroutineContext().ensureActive()
                    if (!appSettings.edgeAiEnabled.value || photoRepository.isWipeInProgress()) {
                        return@withLock AiIndexPassOutcome.ABORTED_OR_DISABLED
                    }
                    if (shouldPauseForConstraints()) {
                        Log.i(TAG, "Charging/Wi-Fi constraint lost mid-batch; pausing AI indexing pass")
                        if (newFacesBatch.isNotEmpty()) {
                            clusterer.assignDetectedFaces(newFacesBatch, config)
                            newFacesBatch.clear()
                        }
                        _indexingProgress.value = _indexingProgress.value.copy(
                            isRunning = false,
                            stage = AiIndexingStage.IDLE
                        )
                        return@withLock AiIndexPassOutcome.PAUSED_CONSTRAINTS
                    }
                    if (isThermalThrottled()) {
                        Log.w(TAG, "Thermal status >= SEVERE; pausing AI indexing pass")
                        if (newFacesBatch.isNotEmpty()) {
                            clusterer.assignDetectedFaces(newFacesBatch, config)
                            newFacesBatch.clear()
                        }
                        _indexingProgress.value = _indexingProgress.value.copy(
                            isRunning = false,
                            pausedThermal = true
                        )
                        return@withLock AiIndexPassOutcome.PAUSED_THERMAL
                    }
                    if (isThermalModerate()) {
                        kotlinx.coroutines.delay(350L)
                    }

                    val existingState = aiDao.getAiState(asset.id)
                    var bitmap: android.graphics.Bitmap? = null
                    try {
                        bitmap = imageProvider.loadBoundedBitmap(asset, refreshedUrls)
                        if (bitmap == null) {
                            aiDao.upsertAiState(
                                (existingState ?: PhotoAiStateEntity(asset.id, asset.masterId)).copy(
                                    errorCount = (existingState?.errorCount ?: 0) + 1,
                                    indexedAt = System.currentTimeMillis()
                                )
                            )
                            continue
                        }

                        var completed = existingState?.completedFlags ?: 0
                        var vVer = existingState?.visionVersion ?: 0
                        var fVer = existingState?.faceVersion ?: 0
                        var oVer = existingState?.ocrVersion ?: 0
                        var slot = existingState?.vectorSlot ?: -1

                        if (doSemantic && ((completed and PhotoAiFlags.SEMANTIC) == 0 || vVer < MODEL_VER_VISION)) {
                            val vec = sigLip2Engine.encodeImage(bitmap)
                            val targetSlot = if (slot >= 0) slot else nextSlot++
                            vectorStore.putVector(targetSlot, vec)
                            slot = targetSlot
                            completed = completed or PhotoAiFlags.SEMANTIC
                            vVer = MODEL_VER_VISION
                        }

                        if (doFacePet && ((completed and PhotoAiFlags.FACE_PET) == 0 || fVer != faceReqVer)) {
                            if (skipScreenshots && isLikelyScreenshot(asset, screenshotAssetIds)) {
                                database.withTransaction {
                                    aiDao.deleteAutoDetectedFacesForAsset(asset.id)
                                    collectionDao.deleteAutoLinksForAssetUnlessManualLocked(asset.id)
                                }
                                cleanedStaleLinks = true
                                completed = completed or PhotoAiFlags.FACE_PET
                                fVer = faceReqVer
                            } else {
                                val oldFaces = aiDao.getFacesForAsset(asset.id)
                                val oldLockedHumans = oldFaces.filter {
                                    it.subjectKind == PhotoAiFlags.SUBJECT_HUMAN &&
                                        PhotoAiFlags.isAssignmentPinned(it.manualOverride) &&
                                        !it.assignedPersonId.isNullOrBlank()
                                }
                                val oldLockedPets = oldFaces.filter {
                                    it.subjectKind == PhotoAiFlags.SUBJECT_PET &&
                                        PhotoAiFlags.isAssignmentPinned(it.manualOverride) &&
                                        !it.assignedPersonId.isNullOrBlank()
                                }

                                val assetFaces = mutableListOf<PhotoDetectedFaceEntity>()
                                val avatarReplacements = mutableListOf<Pair<String, String>>()
                                val now = System.currentTimeMillis()
                                val humans = faceEngine.detectAndEmbedFaces(bitmap, config.tier)
                                for (h in humans) {
                                    val bbox = formatBboxJson(h.x1Norm, h.y1Norm, h.x2Norm, h.y2Norm, h.frontalScore)
                                    val inherited = findMatchingLockedFace(
                                        x1 = h.x1Norm,
                                        y1 = h.y1Norm,
                                        x2 = h.x2Norm,
                                        y2 = h.y2Norm,
                                        newCount = humans.size,
                                        oldLocked = oldLockedHumans
                                    )
                                    val oldAvatarMatch = inherited ?: findMatchingLockedFace(
                                        x1 = h.x1Norm,
                                        y1 = h.y1Norm,
                                        x2 = h.x2Norm,
                                        y2 = h.y2Norm,
                                        newCount = humans.size,
                                        oldLocked = oldFaces.filter { it.subjectKind == PhotoAiFlags.SUBJECT_HUMAN }
                                    )
                                    val faceId = UUID.randomUUID().toString()
                                    val avatarPath = clusterer.saveAvatarBitmap(faceId, h.alignedAvatar)
                                    h.alignedAvatar.recycle()
                                    val oldAvatarPath = oldAvatarMatch?.avatarPath?.takeIf { it.isNotBlank() }
                                    if (oldAvatarPath != null && !avatarPath.isNullOrBlank()) {
                                        avatarReplacements += oldAvatarPath to avatarPath
                                    }
                                    assetFaces += PhotoDetectedFaceEntity(
                                        faceId = faceId,
                                        assetId = asset.id,
                                        subjectKind = PhotoAiFlags.SUBJECT_HUMAN,
                                        bboxJson = bbox,
                                        qualityScore = h.qualityScore,
                                        embeddingBlob = ClusterMatchingEngine.floatsToBytes(h.embedding),
                                        avatarPath = avatarPath,
                                        assignedPersonId = inherited?.assignedPersonId,
                                        manualOverride = inherited?.manualOverride ?: PhotoAiFlags.MANUAL_AUTO,
                                        rejectedPersonIds = inherited?.rejectedPersonIds.orEmpty(),
                                        createdAt = now,
                                        modelVersion = config.humanModelVer
                                    )
                                }
                                if (canEmbedPets) {
                                    val pets = petEngine.detectAndEmbedPets(
                                        sourceBitmap = bitmap,
                                        tier = config.tier,
                                        useDinoV2 = config.useDinoV2Pets
                                    )
                                    for (p in pets) {
                                        val bbox = formatBboxJson(p.x1Norm, p.y1Norm, p.x2Norm, p.y2Norm)
                                        val inherited = findMatchingLockedFace(
                                            x1 = p.x1Norm,
                                            y1 = p.y1Norm,
                                            x2 = p.x2Norm,
                                            y2 = p.y2Norm,
                                            newCount = pets.size,
                                            oldLocked = oldLockedPets
                                        )
                                        val faceId = UUID.randomUUID().toString()
                                        val avatarPath = clusterer.saveAvatarBitmap(faceId, p.cropAvatar)
                                        p.cropAvatar.recycle()
                                        val oldPetAvatarPath = inherited?.avatarPath?.takeIf { it.isNotBlank() }
                                        if (oldPetAvatarPath != null && !avatarPath.isNullOrBlank()) {
                                            avatarReplacements += oldPetAvatarPath to avatarPath
                                        }
                                        assetFaces += PhotoDetectedFaceEntity(
                                            faceId = faceId,
                                            assetId = asset.id,
                                            subjectKind = PhotoAiFlags.SUBJECT_PET,
                                            bboxJson = bbox,
                                            qualityScore = p.score,
                                            embeddingBlob = ClusterMatchingEngine.floatsToBytes(p.embedding),
                                            avatarPath = avatarPath,
                                            assignedPersonId = inherited?.assignedPersonId,
                                            manualOverride = inherited?.manualOverride ?: PhotoAiFlags.MANUAL_AUTO,
                                            rejectedPersonIds = inherited?.rejectedPersonIds.orEmpty(),
                                            createdAt = now,
                                            modelVersion = config.petModelVer
                                        )
                                    }
                                }
                                database.withTransaction {
                                    aiDao.deleteAllFacesForAsset(asset.id)
                                    if (assetFaces.isNotEmpty()) {
                                        aiDao.upsertDetectedFaces(assetFaces)
                                    }
                                    for ((oldAv, newAv) in avatarReplacements) {
                                        collectionDao.replacePersonLocalAvatarPath(oldAv, newAv)
                                    }
                                    collectionDao.deleteAutoLinksForAssetUnlessManualLocked(asset.id)
                                }
                                val newAvatarPaths = assetFaces.mapNotNull { it.avatarPath }.toSet()
                                for (oldFace in oldFaces) {
                                    val oldPath = oldFace.avatarPath?.takeIf { it.isNotBlank() } ?: continue
                                    if (oldPath !in newAvatarPaths) {
                                        runCatching { File(oldPath).delete() }
                                    }
                                }
                                cleanedStaleLinks = true
                                newFacesBatch += assetFaces
                                completed = completed or PhotoAiFlags.FACE_PET
                                fVer = faceReqVer
                            }
                        }

                        if (doOcr && ((completed and PhotoAiFlags.OCR) == 0 || oVer < MODEL_VER_OCR)) {
                            val text = ocrEngine.recognizeText(bitmap)
                            aiDao.upsertOcrText(
                                PhotoOcrTextEntity(
                                    assetId = asset.id,
                                    recognizedText = text,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            completed = completed or PhotoAiFlags.OCR
                            oVer = MODEL_VER_OCR
                        }

                        aiDao.upsertAiState(
                            PhotoAiStateEntity(
                                assetId = asset.id,
                                masterId = asset.masterId,
                                recordChangeTag = asset.recordChangeTag,
                                completedFlags = completed,
                                visionVersion = vVer,
                                faceVersion = fVer,
                                ocrVersion = oVer,
                                vectorSlot = slot,
                                indexedAt = System.currentTimeMillis(),
                                errorCount = 0
                            )
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e: Exception) {
                        Log.w(TAG, "AI index error for asset=${asset.id}: ${e.message}")
                        aiDao.upsertAiState(
                            (existingState ?: PhotoAiStateEntity(asset.id, asset.masterId)).copy(
                                errorCount = (existingState?.errorCount ?: 0) + 1,
                                indexedAt = System.currentTimeMillis()
                            )
                        )
                    } finally {
                        bitmap?.recycle()
                    }

                    processed++
                    _indexingProgress.value = _indexingProgress.value.copy(
                        processedInRun = processed,
                        stage = AiIndexingStage.ANALYZING_PHOTOS
                    )
                }

                if (newFacesBatch.isNotEmpty()) {
                    clusterer.assignDetectedFaces(newFacesBatch, config)
                } else if (cleanedStaleLinks) {
                    collectionDao.deleteEmptyUnverifiedLocalPersons()
                    notifyMediaCatalogChanged()
                }
            }
            if (doFacePet && appSettings.edgeAiFaceRescanFinalizedEpoch < FACE_PIPELINE_EPOCH) {
                val remaining = aiDao.countPendingAssetsForAi(
                    requiredFlags, visionReqVer, faceReqVer, ocrReqVer
                )
                if (remaining == 0) {
                    Log.i(TAG, "Full frontal-score rescan finished; rebuilding all clusters for epoch=$FACE_PIPELINE_EPOCH")
                    clusterer.rebuildAllClusters(
                        enableFace = true,
                        enablePet = canEmbedPets,
                        tier = config.tier,
                        useDinoV2 = config.useDinoV2Pets
                    )
                    appSettings.edgeAiFaceRescanFinalizedEpoch = FACE_PIPELINE_EPOCH
                }
            }
            _indexingProgress.value = AiIndexingProgress(
                isRunning = false,
                processedInRun = processed,
                alreadyIndexedAtStart = alreadyDone,
                visibleTotal = visibleTotal
            )
            AiIndexPassOutcome.COMPLETED
        } finally {
            sessionPool.releaseIndexingSessions()
        }
        }
    }

    suspend fun searchSemanticAndOcr(
        query: String,
        mediaFilterSqlCode: String,
        topSemanticK: Int = 180
    ): Pair<List<String>, List<String>> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || !appSettings.edgeAiEnabled.value) {
            return@withContext emptyList<String>() to emptyList()
        }
        val packs = modelManager.state.value
        val ocrHits = if (appSettings.edgeAiOcrEnabled.value && packs.hasOcr) {
            aiDao.searchOcrAssetIds(trimmed, mediaFilterSqlCode, 200)
        } else {
            emptyList()
        }

        val semanticHits = if (appSettings.edgeAiSemanticEnabled.value && packs.hasSemantic) {
            runCatching {
                val queryVec = sigLip2Engine.encodeText(trimmed)
                val response = vectorStore.searchAdaptiveTopK(
                    queryNormalized = queryVec,
                    minScore = SEMANTIC_MIN_SCORE,
                    minZScore = SEMANTIC_MIN_Z_SCORE,
                    certainScore = SEMANTIC_CERTAIN_SCORE,
                    maxDropFromTop = SEMANTIC_MAX_DROP_FROM_TOP,
                    topK = topSemanticK
                )
                val topSlots = response.hits
                Log.i(
                    TAG,
                    "Semantic query='$trimmed' slots=${response.validSlots} p50=${"%.3f".format(response.medianScore)} " +
                        "sigma=${"%.3f".format(response.lowerSigma)} cutoff=${"%.3f".format(response.effectiveMinScore)} " +
                        "hits=${topSlots.size} top=${
                            topSlots.take(5).joinToString { "${it.slot}:${"%.3f".format(it.score)}" }
                        }"
                )
                if (topSlots.isEmpty()) {
                    emptyList()
                } else {
                    val slotToAsset = aiDao.getAllVectorSlots().associate { it.vectorSlot to it.assetId }
                    topSlots.mapNotNull { slotToAsset[it.slot] }
                }
            }.onFailure {
                Log.w(TAG, "Semantic search failed for '$trimmed': ${it.message}", it)
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        ocrHits to semanticHits
    }

    /**
     * Queries only persisted offline OCR text matches in Room (no metadata SQL or SigLIP 2 inference).
     */
    suspend fun searchOcrOnly(
        query: String,
        limit: Int = 300
    ): List<String> = withContext(Dispatchers.Default) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || !appSettings.edgeAiEnabled.value || !appSettings.edgeAiOcrEnabled.value) {
            return@withContext emptyList()
        }
        aiDao.searchOcrAssetIds(trimmed, "ALL", limit)
    }

    /**
     * Fast non-blocking IPC lookup for System Photo Picker (`ICloudMediaProvider`):
     * always queries local SQL OCR text and only adds semantic vector matches when `text_model_int8.onnx`
     * + `siglip_v1.vec` are already warm in memory (never blocks IPC cold-loading 283 MB weights).
     */
    suspend fun searchForSystemPickerNonBlocking(
        query: String,
        mediaFilterSqlCode: String
    ): Pair<List<String>, List<String>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || !appSettings.edgeAiEnabled.value) {
            return emptyList<String>() to emptyList()
        }
        val packs = modelManager.state.value
        val ocrHits = if (appSettings.edgeAiOcrEnabled.value && packs.hasOcr) {
            aiDao.searchOcrAssetIds(trimmed, mediaFilterSqlCode, 120)
        } else {
            emptyList()
        }
        val semanticHits = if (
            appSettings.edgeAiSemanticEnabled.value &&
            packs.hasSemantic &&
            sessionPool.isTextModelWarm() &&
            vectorStore.loadedSlotCount() > 0
        ) {
            runCatching {
                val qVec = sigLip2Engine.encodeText(trimmed)
                val response = vectorStore.searchAdaptiveTopK(
                    queryNormalized = qVec,
                    minScore = SEMANTIC_MIN_SCORE,
                    minZScore = SEMANTIC_MIN_Z_SCORE,
                    certainScore = SEMANTIC_CERTAIN_SCORE,
                    maxDropFromTop = SEMANTIC_MAX_DROP_FROM_TOP,
                    topK = 100
                )
                val slotMap = aiDao.getAllVectorSlots().associate { it.vectorSlot to it.assetId }
                response.hits.mapNotNull { slotMap[it.slot] }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        return ocrHits to semanticHits
    }

    suspend fun warmupTextSearchModel() {
        if (!isSemanticReady()) return
        runCatching {
            vectorStore.ensureLoaded()
            sigLip2Engine.ensureTextReady()
        }.onFailure {
            Log.w(TAG, "Semantic search warmup failed: ${it.message}")
        }
    }

    suspend fun onSearchClosed() {
        sessionPool.scheduleTextIdleRelease(delayMs = 60_000L)
    }

    /**
     * Re-runs PP-OCRv4 on the high-resolution image (up to 2048px, 1280px det / 640px rec)
     * when the user opens the photo details sheet, writing the refined text back into Room.
     */
    suspend fun reRunHighResOcrForAsset(asset: PhotoAssetEntity): String? = withContext(Dispatchers.IO) {
        if (asset.mediaType.equals("VIDEO", ignoreCase = true)) return@withContext null
        if (!appSettings.edgeAiEnabled.value || !appSettings.edgeAiOcrEnabled.value) {
            return@withContext null
        }
        if (!modelManager.state.value.hasOcr) return@withContext null
        val loaded = imageProvider.loadHighResBitmap(asset) ?: return@withContext null
        val (bitmap, shouldRecycle) = loaded
        try {
            val text = ocrEngine.recognizeText(bitmap, highRes = true).trim()
            aiDao.upsertOcrText(
                PhotoOcrTextEntity(
                    assetId = asset.id,
                    recognizedText = text,
                    updatedAt = System.currentTimeMillis()
                )
            )
            text
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "High-res OCR failed for asset=${asset.id}: ${t.message}")
            null
        } finally {
            if (shouldRecycle && !bitmap.isRecycled) bitmap.recycle()
        }
    }

    suspend fun onTrimMemory() {
        sessionPool.releaseAll()
        sigLip2Engine.releaseTextResources()
        vectorStore.releaseMemory()
    }

    suspend fun wipeAllIndexDataOnly() = withContext(Dispatchers.IO) {
        AiIndexScheduler.cancel(context)
        sessionPool.releaseAll()
        sigLip2Engine.releaseTextResources()
        vectorStore.clear()
        database.withTransaction {
            aiDao.clearAllAiTables()
            collectionDao.clearAllLocalAiPersonAssets()
            collectionDao.clearAllLocalAiPersons()
        }
        File(context.filesDir, "ai_avatars").deleteRecursively()
        File(context.filesDir, "ai_index").deleteRecursively()
        appSettings.edgeAiFaceClusterEpoch = FACE_PIPELINE_EPOCH
        appSettings.edgeAiFaceRescanFinalizedEpoch = FACE_PIPELINE_EPOCH
        notifyMediaCatalogChanged()
    }

    fun areChargingAndWifiSatisfied(): Boolean {
        val batteryStatus = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = batteryStatus?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val batteryStatusCode = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val isCharging = plugged != 0 ||
            batteryStatusCode == BatteryManager.BATTERY_STATUS_CHARGING ||
            (bm?.isCharging == true)
        if (!isCharging) return false

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun isThermalThrottled(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
    }

    private fun isThermalModerate(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
    }

    private fun notifyMediaCatalogChanged() {
        appSettings.bumpPickerCollectionRevision()
        ICloudMediaProvider.notifyCloudMediaChanged(context)
    }

    /**
     * Syncs iCloud's `SCREENSHOT` smart album membership and purges auto-detected faces/links on any
     * screenshot assets that were analyzed before the smart album index was cached.
     */
    suspend fun syncAndPurgeScreenshotsIfEnabled(): Set<String> = withContext(Dispatchers.IO) {
        if (!appSettings.edgeAiSkipScreenshots.value) return@withContext emptySet()
        val syncedIds = runCatching {
            photoRepository.syncScreenshotAssetIdsForAi().getOrNull()
        }.getOrNull()
        val screenshotIds = syncedIds ?: collectionDao.getAssetIdsInAlbum("__SMART_SCREENSHOT").toHashSet()

        val autoFaceAssetIds = aiDao.getAutoDetectedFaceAssetIds()
        if (autoFaceAssetIds.isEmpty()) return@withContext screenshotIds

        val assetsById = mutableMapOf<String, PhotoAssetEntity>()
        autoFaceAssetIds.chunked(400).forEach { chunk ->
            photoRepository.getPhotosByIds(chunk).forEach { assetsById[it.id] = it }
        }
        val toPurge = autoFaceAssetIds.filter { id ->
            id in screenshotIds || assetsById[id]?.let { isLikelyScreenshot(it, screenshotIds) } == true
        }
        if (toPurge.isNotEmpty()) {
            database.withTransaction {
                for (assetId in toPurge) {
                    aiDao.deleteAutoDetectedFacesForAsset(assetId)
                    collectionDao.deleteAutoLinksForAssetUnlessManualLocked(assetId)
                }
                collectionDao.deleteEmptyUnverifiedLocalPersons()
            }
            Log.i(TAG, "Purged auto-detected faces from ${toPurge.size} iCloud/local screenshots")
            notifyMediaCatalogChanged()
        }
        screenshotIds
    }

    private fun isLikelyScreenshot(
        asset: PhotoAssetEntity,
        screenshotAlbumIds: Set<String>
    ): Boolean {
        if (asset.id in screenshotAlbumIds) return true
        if (UploadMediaClassifier.hasScreenshotNamePrefix(asset.filename)) return true
        if (asset.mediaType == "VIDEO" && UploadMediaClassifier.hasScreenRecordingNamePrefix(asset.filename)) {
            return true
        }
        if (asset.itemType.equals("public.png", ignoreCase = true) && asset.mediaType == "IMAGE") {
            val exif = asset.exifJson
            if (exif.isNullOrBlank() || (!exif.contains("\"make\"", ignoreCase = true) && !exif.contains("\"model\"", ignoreCase = true))) {
                return true
            }
        }
        return false
    }

    private fun findMatchingLockedFace(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        newCount: Int,
        oldLocked: List<PhotoDetectedFaceEntity>
    ): PhotoDetectedFaceEntity? {
        if (oldLocked.isEmpty()) return null
        if (oldLocked.size == 1 && newCount == 1) return oldLocked.first()
        var best: PhotoDetectedFaceEntity? = null
        var bestIou = 0.35f
        for (old in oldLocked) {
            val box = parseBboxJson(old.bboxJson) ?: continue
            val iou = BitmapAiUtils.iou(x1, y1, x2, y2, box[0], box[1], box[2], box[3])
            if (iou >= bestIou) {
                bestIou = iou
                best = old
            }
        }
        return best
    }

    private fun parseBboxJson(raw: String): FloatArray? = runCatching {
        val obj = JSONObject(raw)
        floatArrayOf(
            obj.getDouble("x1").toFloat(),
            obj.getDouble("y1").toFloat(),
            obj.getDouble("x2").toFloat(),
            obj.getDouble("y2").toFloat()
        )
    }.getOrNull()

    private fun formatBboxJson(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        frontalScore: Float? = null,
        isOriginal: Boolean = false
    ): String =
        JSONObject().apply {
            put("x1", x1.toDouble())
            put("y1", y1.toDouble())
            put("x2", x2.toDouble())
            put("y2", y2.toDouble())
            if (frontalScore != null) {
                put("frontal", frontalScore.toDouble())
            }
            if (isOriginal) {
                put("src", "orig")
            }
        }.toString()

    companion object {
        private const val TAG = "AiPhotoCoordinator"
        private const val BATCH_SIZE = 12
        private const val MODEL_VER_VISION = 1
        private const val MODEL_VER_FACE = 1
        private const val MODEL_VER_OCR = 1
        const val FACE_PIPELINE_EPOCH = 2
        private const val SEMANTIC_MIN_SCORE = CompactVectorStore.DEFAULT_ADAPTIVE_MIN_SCORE
        private const val SEMANTIC_MIN_Z_SCORE = CompactVectorStore.DEFAULT_ADAPTIVE_Z_SCORE
        private const val SEMANTIC_CERTAIN_SCORE = CompactVectorStore.DEFAULT_CERTAIN_SCORE
        private const val SEMANTIC_MAX_DROP_FROM_TOP = CompactVectorStore.DEFAULT_MAX_DROP_FROM_TOP
    }
}
