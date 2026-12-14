package app.acloudroid.qwq.feature.photos.ai.cluster

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.room.withTransaction
import app.acloudroid.qwq.data.settings.AiVisionTier
import app.acloudroid.qwq.feature.photos.ai.engine.DinoV2Engine
import app.acloudroid.qwq.feature.photos.ai.engine.FacePipelineEngine
import app.acloudroid.qwq.feature.photos.ai.engine.PetPipelineEngine
import app.acloudroid.qwq.feature.photos.ai.engine.SigLip2Engine
import app.acloudroid.qwq.feature.photos.ai.store.CompactVectorStore
import app.acloudroid.qwq.feature.photos.data.PhotoDatabase
import app.acloudroid.qwq.feature.photos.data.db.PERSON_SOURCE_LOCAL_AI
import app.acloudroid.qwq.feature.photos.data.db.PhotoAiFlags
import app.acloudroid.qwq.feature.photos.data.db.PhotoDetectedFaceEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonAssetEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonEntity
import app.acloudroid.qwq.feature.photos.data.db.PhotoPersonRejectionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

data class ClusterPersonPrototype(
    val personId: String,
    val subjectKind: Int,
    val vectors: MutableList<FloatArray>,
    val priorityVectors: MutableList<FloatArray> = mutableListOf(),
    val negativeVectors: MutableList<FloatArray> = mutableListOf(),
    var adaptiveCentroid: FloatArray? = null
)

/**
 * Pure-Kotlin self-learning matching & clustering core (fully unit-testable on JVM).
 *
 * Supports:
 * - Priority + Farthest-Point diverse prototype selection (preserving manual angles/glasses/bangs)
 * - Weighted adaptive centroid with hard-negative push ("Not xxx" repulsion boundary)
 * - Model-calibrated cosine thresholds (`w600k_mbf` / `w600k_r50` / `glintr100` / `SigLIP2` / `DINOv2`)
 */
internal object ClusterMatchingEngine {
    const val HUMAN_MATCH_THRESHOLD_V1 = 0.41f
    const val HUMAN_MATCH_THRESHOLD_R50 = 0.39f
    const val HUMAN_MATCH_THRESHOLD_GLINT = 0.37f
    const val HUMAN_MARGIN_THRESHOLD = 0.05f

    const val PET_MATCH_THRESHOLD_SIGLIP2 = 0.72f
    const val PET_MATCH_THRESHOLD_DINOV2 = 0.60f
    const val PET_MARGIN_THRESHOLD = 0.04f

    const val MAX_PROTOTYPES_PER_PERSON = 20
    const val MAX_PRIORITY_PROTOTYPES = 12
    const val MAX_NEGATIVE_PROTOTYPES = 12
    const val PRIORITY_MANUAL_BONUS = 0.025f
    const val HARD_NEGATIVE_CENTROID_PUSH = 0.35f
    const val HARD_NEGATIVE_MARGIN = 0.03f

    fun isSeedCropPet(detectionType: Int, petScore: Float, humanScore: Float): Boolean = when {
        detectionType >= 2 -> true
        detectionType == 1 -> false
        else -> petScore >= 0.35f && (petScore >= humanScore || humanScore < 0.72f)
    }

    fun matchThreshold(subjectKind: Int, modelVersion: Int): Float =
        if (subjectKind == PhotoAiFlags.SUBJECT_PET) {
            when (modelVersion) {
                PhotoAiFlags.PET_MODEL_VER_DINOV2 -> PET_MATCH_THRESHOLD_DINOV2
                else -> PET_MATCH_THRESHOLD_SIGLIP2
            }
        } else {
            when (modelVersion) {
                3 -> HUMAN_MATCH_THRESHOLD_GLINT
                2 -> HUMAN_MATCH_THRESHOLD_R50
                else -> HUMAN_MATCH_THRESHOLD_V1
            }
        }

    fun localClusterMergeThreshold(subjectKind: Int, modelVersion: Int): Float =
        (matchThreshold(subjectKind, modelVersion) + 0.03f).coerceAtMost(0.95f)

    fun hardNegativeFloor(subjectKind: Int, modelVersion: Int): Float =
        (matchThreshold(subjectKind, modelVersion) - 0.06f).coerceAtLeast(0.28f)

    /**
     * Builds a diverse prototype bank prioritizing [priorityVectors] (user-locked edits & seeds)
     * followed by greedy Farthest-Point Sampling from [autoVectors] to cover cross-pose/lighting
     * variation without admitting incoherent outliers.
     */
    fun selectDiversePrototypes(
        priorityVectors: List<FloatArray>,
        autoVectors: List<FloatArray>,
        minCoherence: Float,
        maxTotal: Int = MAX_PROTOTYPES_PER_PERSON,
        maxPriority: Int = MAX_PRIORITY_PROTOTYPES
    ): Pair<List<FloatArray>, List<FloatArray>> {
        val keptPriority = priorityVectors.take(maxPriority)
        val remainingBudget = (maxTotal - keptPriority.size).coerceAtLeast(0)
        if (remainingBudget == 0 || autoVectors.isEmpty()) {
            return keptPriority to emptyList()
        }

        val selectedAll = keptPriority.toMutableList()
        val chosenAuto = mutableListOf<FloatArray>()
        val pool = autoVectors.toMutableList()

        while (chosenAuto.size < remainingBudget && pool.isNotEmpty()) {
            var bestIdx = -1
            var bestMinMaxSim = Float.POSITIVE_INFINITY
            var fallbackIdx = -1
            var fallbackMaxSim = Float.NEGATIVE_INFINITY

            for (i in pool.indices) {
                val cand = pool[i]
                if (selectedAll.isEmpty()) {
                    bestIdx = i
                    break
                }
                var maxSimToSelected = Float.NEGATIVE_INFINITY
                for (sel in selectedAll) {
                    val sim = cosineNormalized(cand, sel)
                    if (sim > maxSimToSelected) maxSimToSelected = sim
                }
                if (maxSimToSelected >= minCoherence) {
                    if (maxSimToSelected < bestMinMaxSim) {
                        bestMinMaxSim = maxSimToSelected
                        bestIdx = i
                    }
                } else if (maxSimToSelected > fallbackMaxSim) {
                    fallbackMaxSim = maxSimToSelected
                    fallbackIdx = i
                }
            }

            val pickIdx = if (bestIdx >= 0) bestIdx else if (selectedAll.isEmpty()) fallbackIdx else -1
            if (pickIdx < 0) break
            val picked = pool.removeAt(pickIdx)
            chosenAuto += picked
            selectedAll += picked
        }
        return keptPriority to chosenAuto
    }

    /**
     * Computes an L2-normalized class centroid shifted away from confusable negative samples ("Not xxx").
     */
    fun computeAdaptiveCentroid(
        priorityVectors: List<FloatArray>,
        autoVectors: List<FloatArray>,
        negativeVectors: List<FloatArray>
    ): FloatArray? {
        val sample = priorityVectors.firstOrNull() ?: autoVectors.firstOrNull() ?: return null
        val dim = sample.size
        if (dim == 0) return null

        val posSum = FloatArray(dim)
        var posWeightSum = 0f
        for (v in priorityVectors) {
            if (v.size != dim) continue
            for (d in 0 until dim) posSum[d] += v[d] * 2.0f
            posWeightSum += 2.0f
        }
        for (v in autoVectors) {
            if (v.size != dim) continue
            for (d in 0 until dim) posSum[d] += v[d]
            posWeightSum += 1.0f
        }
        if (posWeightSum <= 0f) return null
        val posMean = CompactVectorStore.l2Normalize(posSum)

        val confusableNegs = negativeVectors.filter { neg ->
            neg.size == dim && cosineNormalized(neg, posMean) >= 0.15f
        }
        if (confusableNegs.isEmpty()) return posMean

        val negSum = FloatArray(dim)
        for (neg in confusableNegs) {
            for (d in 0 until dim) negSum[d] += neg[d]
        }
        val negMean = CompactVectorStore.l2Normalize(negSum)
        val shifted = FloatArray(dim) { d -> posMean[d] - HARD_NEGATIVE_CENTROID_PUSH * negMean[d] }
        return CompactVectorStore.l2Normalize(shifted)
    }

    fun findBestMatchingPerson(
        embedding: FloatArray,
        subjectKind: Int,
        blockedPersonIds: Set<String>,
        prototypes: Map<String, ClusterPersonPrototype>,
        modelVersion: Int = 1
    ): String? {
        val threshold = matchThreshold(subjectKind, modelVersion)
        val minMargin = if (subjectKind == PhotoAiFlags.SUBJECT_PET) PET_MARGIN_THRESHOLD else HUMAN_MARGIN_THRESHOLD
        val negFloor = hardNegativeFloor(subjectKind, modelVersion)

        var bestId: String? = null
        var bestScore = Float.NEGATIVE_INFINITY
        var secondScore = Float.NEGATIVE_INFINITY

        for ((pid, proto) in prototypes) {
            if (proto.subjectKind != subjectKind || pid in blockedPersonIds) continue
            if (proto.vectors.isEmpty() && proto.priorityVectors.isEmpty()) continue

            var maxPos = Float.NEGATIVE_INFINITY
            var maxPriority = Float.NEGATIVE_INFINITY
            for (v in proto.priorityVectors) {
                val sim = cosineNormalized(embedding, v)
                if (sim > maxPriority) maxPriority = sim
                if (sim > maxPos) maxPos = sim
            }
            for (v in proto.vectors) {
                val sim = cosineNormalized(embedding, v)
                if (sim > maxPos) maxPos = sim
            }
            if (maxPos == Float.NEGATIVE_INFINITY) continue

            // Self-learned hard negative guard ("Not xxx" suppression).
            if (proto.negativeVectors.isNotEmpty()) {
                var maxNeg = Float.NEGATIVE_INFINITY
                for (neg in proto.negativeVectors) {
                    val sim = cosineNormalized(embedding, neg)
                    if (sim > maxNeg) maxNeg = sim
                }
                if (maxNeg >= negFloor && maxNeg >= maxPos - HARD_NEGATIVE_MARGIN) {
                    continue
                }
            }

            val cent = proto.adaptiveCentroid
            val baseScore = if (cent != null) {
                0.82f * maxPos + 0.18f * cosineNormalized(embedding, cent)
            } else {
                maxPos
            }
            val bonus = if (maxPriority >= threshold) PRIORITY_MANUAL_BONUS else 0f
            val finalScore = baseScore + bonus

            if (finalScore > bestScore) {
                secondScore = bestScore
                bestScore = finalScore
                bestId = pid
            } else if (finalScore > secondScore) {
                secondScore = finalScore
            }
        }

        if (bestId == null || bestScore < threshold) return null
        if (secondScore > threshold && (bestScore - secondScore) < minMargin) {
            return null
        }
        return bestId
    }

    fun pairSimilarity(
        a: ClusterPersonPrototype,
        b: ClusterPersonPrototype
    ): Float {
        var best = Float.NEGATIVE_INFINITY
        val aAll = a.priorityVectors + a.vectors
        val bAll = b.priorityVectors + b.vectors
        for (va in aAll) {
            for (vb in bAll) {
                val sim = cosineNormalized(va, vb)
                if (sim > best) best = sim
            }
        }
        return best
    }

    fun cosineNormalized(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
        }
        return dot
    }

    fun floatsToBytes(arr: FloatArray): ByteArray {
        val buf = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in arr) buf.putFloat(f)
        return buf.array()
    }

    fun bytesToFloats(bytes: ByteArray): FloatArray {
        val count = bytes.size / 4
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(count) { buf.getFloat() }
    }

    fun parseRejectedSet(raw: String): MutableSet<String> =
        raw.split(',').mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }.toMutableSet()

    fun formatRejectedSet(set: Set<String>): String =
        set.filter { it.isNotBlank() }.distinct().sorted().joinToString(",")
}

/**
 * Coordinates iCloud `CPLFaceCrop` cold-start seed extraction, incremental face/pet clustering,
 * connected-component cluster consolidation, and self-learning human-in-the-loop backfill.
 */
class AiPersonClusterer(
    private val context: Context,
    private val database: PhotoDatabase,
    private val ensureFreshFaceCrops: suspend () -> Unit,
    private val faceEngine: FacePipelineEngine,
    private val sigLip2Engine: SigLip2Engine,
    private val petEngine: PetPipelineEngine? = null,
    private val dinoV2Engine: DinoV2Engine? = null,
    private val activeConfigProvider: () -> ActiveVisionConfig = { ActiveVisionConfig() },
    private val onDataChanged: () -> Unit = {}
) {
    data class ActiveVisionConfig(
        val tier: AiVisionTier = AiVisionTier.LIGHTWEIGHT,
        val useDinoV2Pets: Boolean = false
    ) {
        val humanModelVer: Int get() = tier.humanModelVer
        val petModelVer: Int get() = if (useDinoV2Pets) PhotoAiFlags.PET_MODEL_VER_DINOV2 else PhotoAiFlags.PET_MODEL_VER_SIGLIP2
    }

    private val collectionDao = database.photoCollectionDao()
    private val aiDao = database.photoAiDao()
    private val clusterMutex = Mutex()

    private val avatarsDir: File = File(context.filesDir, "ai_avatars").apply {
        mkdirs()
        File(this, ".nomedia").let { if (!it.exists()) runCatching { it.createNewFile() } }
    }

    fun saveAvatarBitmap(faceId: String, bitmap: Bitmap): String? = runCatching {
        val f = File(avatarsDir, "$faceId.jpg")
        FileOutputStream(f).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        f.absolutePath
    }.getOrNull()

    suspend fun seedCloudAnchorsIfNeeded(
        enableFace: Boolean,
        enablePet: Boolean,
        tier: AiVisionTier = activeConfigProvider().tier,
        useDinoV2: Boolean = activeConfigProvider().useDinoV2Pets,
        consolidateAfterSeed: Boolean = true,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ) = withContext(Dispatchers.IO) {
        if (!enableFace && !enablePet) return@withContext
        val cloudPeople = collectionDao.getCloudPersonsWithCrop()
            .filter { it.mergeTargetId == null && !it.faceCropId.isNullOrBlank() }
        if (cloudPeople.isEmpty()) return@withContext

        val targetHumanVer = tier.humanModelVer
        val targetPetVer = if (useDinoV2) PhotoAiFlags.PET_MODEL_VER_DINOV2 else PhotoAiFlags.PET_MODEL_VER_SIGLIP2
        val existingSeeds = aiDao.getFacesForAsset(SEED_ASSET_ID).associateBy { it.faceId }
        val staleNeeded = cloudPeople.filter { p ->
            val seed = existingSeeds[seedFaceId(p.id)]
            val expectedVer = if (seed?.subjectKind == PhotoAiFlags.SUBJECT_PET) targetPetVer else targetHumanVer
            seed == null || seed.bboxJson != SEED_BBOX_V4 || seed.modelVersion != expectedVer
        }
        if (staleNeeded.isEmpty()) return@withContext

        onProgress?.invoke(0, staleNeeded.size)
        runCatching { ensureFreshFaceCrops() }
        val refreshedPeople = collectionDao.getCloudPersonsWithCrop()
            .filter { it.mergeTargetId == null }
            .associateBy { it.id }

        val pendingBatch = mutableListOf<PhotoDetectedFaceEntity>()
        var totalInserted = 0
        staleNeeded.forEachIndexed { idx, p ->
            currentCoroutineContext().ensureActive()
            val fresh = refreshedPeople[p.id] ?: p
            val url = fresh.faceCropUrl?.takeIf { it.isNotBlank() }
            if (url != null) {
                val bmp = downloadCropBitmap(url)
                if (bmp != null) {
                    try {
                        val petScore = if (fresh.detectionType == 0 && enablePet) petEngine?.bestPetScore(bmp, tier) ?: 0f else 0f
                        val humanScore = if (fresh.detectionType == 0 && enableFace) faceEngine.bestHumanFaceScore(bmp, tier) else 0f
                        val isPet = ClusterMatchingEngine.isSeedCropPet(fresh.detectionType, petScore, humanScore)
                        if ((isPet && enablePet) || (!isPet && enableFace)) {
                            val vec = if (isPet) {
                                if (useDinoV2 && dinoV2Engine != null) {
                                    dinoV2Engine.encodeImage(bmp)
                                } else {
                                    sigLip2Engine.encodeImage(bmp)
                                }
                            } else {
                                faceEngine.embedSeedFaceCrop(bmp, tier)
                            }
                            if (vec.isNotEmpty()) {
                                pendingBatch += PhotoDetectedFaceEntity(
                                    faceId = seedFaceId(fresh.id),
                                    assetId = SEED_ASSET_ID,
                                    subjectKind = if (isPet) PhotoAiFlags.SUBJECT_PET else PhotoAiFlags.SUBJECT_HUMAN,
                                    bboxJson = SEED_BBOX_V4,
                                    qualityScore = 1.0f,
                                    embeddingBlob = ClusterMatchingEngine.floatsToBytes(vec),
                                    avatarPath = null,
                                    assignedPersonId = fresh.id,
                                    manualOverride = PhotoAiFlags.MANUAL_LOCKED,
                                    rejectedPersonIds = "",
                                    createdAt = System.currentTimeMillis(),
                                    modelVersion = if (isPet) targetPetVer else targetHumanVer
                                )
                                if (pendingBatch.size >= 5) {
                                    aiDao.upsertDetectedFaces(pendingBatch)
                                    totalInserted += pendingBatch.size
                                    pendingBatch.clear()
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed extracting seed for person=${fresh.id}: ${e.message}")
                    } finally {
                        bmp.recycle()
                    }
                }
            }
            onProgress?.invoke(idx + 1, staleNeeded.size)
        }
        if (pendingBatch.isNotEmpty()) {
            aiDao.upsertDetectedFaces(pendingBatch)
            totalInserted += pendingBatch.size
            pendingBatch.clear()
        }
        if (totalInserted > 0) {
            Log.i(TAG, "Extracted $totalInserted iCloud seed anchors (tier=$tier dinoPet=$useDinoV2)")
            if (consolidateAfterSeed) {
                rescanLocalClustersIncremental(ActiveVisionConfig(tier = tier, useDinoV2Pets = useDinoV2))
            }
        }
    }

    suspend fun assignDetectedFaces(
        faces: List<PhotoDetectedFaceEntity>,
        config: ActiveVisionConfig = activeConfigProvider()
    ) = withContext(Dispatchers.IO) {
        if (faces.isEmpty()) return@withContext
        clusterMutex.withLock {
            assignFacesLocked(faces, config)
            consolidateClustersLocked(config)
        }
    }

    private suspend fun assignFacesLocked(
        faces: List<PhotoDetectedFaceEntity>,
        config: ActiveVisionConfig
    ) {
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        fun rootOf(id: String): String {
            var cur = id
            val visited = mutableSetOf(cur)
            while (true) {
                val next = personById[cur]?.mergeTargetId?.takeIf { it.isNotBlank() } ?: break
                if (!visited.add(next)) break
                cur = next
            }
            return cur
        }

        val namedPrototypes = buildPrototypeMap(
            personById = personById,
            includeUnnamedLocal = false,
            config = config,
            rootOf = ::rootOf
        )
        val localPrototypes = buildPrototypeMap(
            personById = personById,
            includeUnnamedLocal = true,
            config = config,
            rootOf = ::rootOf
        )

        val assetIds = faces.map { it.assetId }.distinct()
        val dbRejections = mutableMapOf<String, MutableSet<String>>()
        val cloudLinksByAsset = mutableMapOf<String, MutableSet<String>>()
        assetIds.chunked(500).forEach { chunk ->
            aiDao.getRejectionsForAssets(chunk).forEach { r ->
                dbRejections.getOrPut(r.assetId) { mutableSetOf() }.add(rootOf(r.personId))
            }
            collectionDao.getCloudLinksForAssets(chunk).forEach { link ->
                val rootPid = rootOf(link.personId)
                val p = personById[rootPid]
                if (p != null && p.verifiedType == 1 && (p.displayName.isNotBlank() || p.fullName.isNotBlank())) {
                    cloudLinksByAsset.getOrPut(link.assetId) { mutableSetOf() }.add(rootPid)
                }
            }
        }

        val facesByAssetAndSubj = faces.groupBy { it.assetId to it.subjectKind }
        val updatedFaces = mutableListOf<PhotoDetectedFaceEntity>()
        val newLocalPersons = mutableListOf<PhotoPersonEntity>()
        val newLinks = mutableListOf<PhotoPersonAssetEntity>()

        for (face in faces) {
            if (face.assetId == SEED_ASSET_ID) continue
            if (face.manualOverride == PhotoAiFlags.MANUAL_DISMISSED) continue
            val expectedVer = if (face.subjectKind == PhotoAiFlags.SUBJECT_PET) config.petModelVer else config.humanModelVer
            if (face.modelVersion != expectedVer) continue

            if (face.manualOverride == PhotoAiFlags.MANUAL_LOCKED && !face.assignedPersonId.isNullOrBlank()) {
                val root = rootOf(face.assignedPersonId)
                newLinks += PhotoPersonAssetEntity(root, face.assetId, PERSON_SOURCE_LOCAL_AI)
                continue
            }

            val emb = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(face.embeddingBlob))
            if (emb.isEmpty()) continue

            val blocked = ClusterMatchingEngine.parseRejectedSet(face.rejectedPersonIds)
                .mapTo(mutableSetOf()) { rootOf(it) }
            dbRejections[face.assetId]?.let { blocked.addAll(it) }

            // 1. Direct 1:1 CloudKit anchor boost: if CloudKit tagged this asset to 1 named person
            // and only 1 subject of this kind was detected, capture this crisp aligned vector for that person.
            var matchedId: String? = null
            val cloudPeopleOnAsset = cloudLinksByAsset[face.assetId].orEmpty()
            val subjSiblings = facesByAssetAndSubj[face.assetId to face.subjectKind].orEmpty()
            if (cloudPeopleOnAsset.size == 1 && subjSiblings.size == 1) {
                val candidateCloudId = cloudPeopleOnAsset.first()
                if (candidateCloudId !in blocked) {
                    val cloudPerson = personById[candidateCloudId]
                    val personIsPet = (cloudPerson?.detectionType ?: 0) >= 2
                    if ((face.subjectKind == PhotoAiFlags.SUBJECT_PET) == personIsPet || cloudPerson?.detectionType == 0) {
                        matchedId = candidateCloudId
                    }
                }
            }

            // 2. Match against named/verified iCloud + named local people (diverse + hard-negative guard).
            if (matchedId == null) {
                matchedId = ClusterMatchingEngine.findBestMatchingPerson(
                    embedding = emb,
                    subjectKind = face.subjectKind,
                    blockedPersonIds = blocked,
                    prototypes = namedPrototypes,
                    modelVersion = expectedVer
                )
            }

            // 3. Fall back to existing local unnamed clusters.
            if (matchedId == null) {
                matchedId = ClusterMatchingEngine.findBestMatchingPerson(
                    embedding = emb,
                    subjectKind = face.subjectKind,
                    blockedPersonIds = blocked,
                    prototypes = localPrototypes,
                    modelVersion = expectedVer
                )
            }

            // 4. Create new local unnamed cluster if unmatched.
            if (matchedId == null) {
                val newPersonId = "${LOCAL_PERSON_PREFIX}${UUID.randomUUID()}"
                val isPet = face.subjectKind == PhotoAiFlags.SUBJECT_PET
                newLocalPersons += PhotoPersonEntity(
                    id = newPersonId,
                    displayName = "",
                    fullName = "",
                    verifiedType = 0,
                    detectionType = if (isPet) 2 else 0,
                    sourceKind = PERSON_SOURCE_LOCAL_AI,
                    localAvatarPath = face.avatarPath
                )
                localPrototypes[newPersonId] = ClusterPersonPrototype(
                    personId = newPersonId,
                    subjectKind = face.subjectKind,
                    vectors = mutableListOf(emb),
                    adaptiveCentroid = emb
                )
                matchedId = newPersonId
            } else {
                val targetPool = if (namedPrototypes.containsKey(matchedId)) namedPrototypes else localPrototypes
                targetPool[matchedId]?.let { proto ->
                    if (proto.vectors.size + proto.priorityVectors.size < ClusterMatchingEngine.MAX_PROTOTYPES_PER_PERSON) {
                        proto.vectors.add(emb)
                        proto.adaptiveCentroid = ClusterMatchingEngine.computeAdaptiveCentroid(
                            proto.priorityVectors,
                            proto.vectors,
                            proto.negativeVectors
                        )
                    }
                }
            }

            updatedFaces += face.copy(assignedPersonId = matchedId)
            newLinks += PhotoPersonAssetEntity(
                personId = matchedId,
                assetId = face.assetId,
                sourceKind = PERSON_SOURCE_LOCAL_AI
            )
        }

        database.withTransaction {
            if (newLocalPersons.isNotEmpty()) collectionDao.upsertPersons(newLocalPersons)
            if (updatedFaces.isNotEmpty()) aiDao.upsertDetectedFaces(updatedFaces)
            if (newLinks.isNotEmpty()) collectionDao.upsertPersonAssetLinks(newLinks)
        }
        if (newLinks.isNotEmpty() || newLocalPersons.isNotEmpty()) {
            onDataChanged()
        }
    }

    /**
     * Self-learning backfill:
     * 1) Sweeps local unnamed clusters against updated named prototypes (absorbing matches unlocked
     *    by user merges, renames, or reassignments with `MANUAL_LOCKED` diverse angles).
     * 2) Consolidates fragmented unnamed local clusters whose vectors strongly match.
     * 3) Deletes empty unverified orphan local cluster rows.
     */
    suspend fun rescanLocalClustersIncremental(config: ActiveVisionConfig = activeConfigProvider()) =
        withContext(Dispatchers.IO) {
            clusterMutex.withLock {
                val changed = consolidateClustersLocked(config)
                if (changed) onDataChanged()
            }
        }

    private suspend fun consolidateClustersLocked(config: ActiveVisionConfig): Boolean {
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        fun rootOf(id: String): String {
            var cur = id
            val visited = mutableSetOf(cur)
            while (true) {
                val next = personById[cur]?.mergeTargetId?.takeIf { it.isNotBlank() } ?: break
                if (!visited.add(next)) break
                cur = next
            }
            return cur
        }

        val namedPrototypes = buildPrototypeMap(
            personById = personById,
            includeUnnamedLocal = false,
            config = config,
            rootOf = ::rootOf
        )
        val localPrototypes = buildPrototypeMap(
            personById = personById,
            includeUnnamedLocal = true,
            config = config,
            rootOf = ::rootOf
        )
        if (localPrototypes.isEmpty()) return false

        val rejectionsByAsset = mutableMapOf<String, MutableSet<String>>()
        aiDao.getAllRejections().forEach { r ->
            rejectionsByAsset.getOrPut(r.assetId) { mutableSetOf() }.add(rootOf(r.personId))
        }

        var anyChange = false
        val facesToUpdate = mutableListOf<PhotoDetectedFaceEntity>()
        val linksToInsert = mutableListOf<PhotoPersonAssetEntity>()
        val assetsToDeleteLinks = mutableListOf<Pair<String, String>>()

        // Phase A: Re-evaluate faces inside local unnamed clusters against updated named prototypes.
        val subjectsAndVers = listOf(
            PhotoAiFlags.SUBJECT_HUMAN to config.humanModelVer,
            PhotoAiFlags.SUBJECT_PET to config.petModelVer
        )
        for ((subj, ver) in subjectsAndVers) {
            val allSubjFaces = aiDao.getFacesBySubjectAndModelVer(subj, ver)
                .filter { it.assetId != SEED_ASSET_ID && it.manualOverride == PhotoAiFlags.MANUAL_AUTO }
            val byLocalCluster = allSubjFaces.filter { f ->
                val pid = f.assignedPersonId ?: return@filter false
                val p = personById[pid]
                p != null && p.sourceKind == PERSON_SOURCE_LOCAL_AI && p.verifiedType == 0 && p.mergeTargetId == null
            }.groupBy { it.assignedPersonId!! }

            for ((clusterId, clusterFaces) in byLocalCluster) {
                var promotedToNamed: String? = null
                val voteCounts = mutableMapOf<String, Int>()
                for (f in clusterFaces) {
                    val emb = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(f.embeddingBlob))
                    if (emb.isEmpty()) continue
                    val blocked = ClusterMatchingEngine.parseRejectedSet(f.rejectedPersonIds)
                        .mapTo(mutableSetOf()) { rootOf(it) }
                    rejectionsByAsset[f.assetId]?.let { blocked.addAll(it) }

                    val match = ClusterMatchingEngine.findBestMatchingPerson(
                        embedding = emb,
                        subjectKind = subj,
                        blockedPersonIds = blocked,
                        prototypes = namedPrototypes,
                        modelVersion = ver
                    )
                    if (match != null) {
                        voteCounts[match] = (voteCounts[match] ?: 0) + 1
                    }
                }
                val topNamed = voteCounts.maxByOrNull { it.value }
                if (topNamed != null) {
                    // Absorb matching cluster into named person cleanly (individual faces only if blocked split exists).
                    promotedToNamed = topNamed.key
                    for (f in clusterFaces) {
                        val blocked = ClusterMatchingEngine.parseRejectedSet(f.rejectedPersonIds)
                            .mapTo(mutableSetOf()) { rootOf(it) }
                        rejectionsByAsset[f.assetId]?.let { blocked.addAll(it) }
                        if (promotedToNamed in blocked) continue
                        facesToUpdate += f.copy(assignedPersonId = promotedToNamed)
                        assetsToDeleteLinks += clusterId to f.assetId
                        linksToInsert += PhotoPersonAssetEntity(
                            personId = promotedToNamed,
                            assetId = f.assetId,
                            sourceKind = PERSON_SOURCE_LOCAL_AI
                        )
                        anyChange = true
                    }
                }
            }
        }

        if (facesToUpdate.isNotEmpty() || linksToInsert.isNotEmpty()) {
            database.withTransaction {
                for ((oldPid, assetId) in assetsToDeleteLinks) {
                    collectionDao.deletePersonAssetLink(oldPid, assetId)
                }
                if (facesToUpdate.isNotEmpty()) aiDao.upsertDetectedFaces(facesToUpdate)
                if (linksToInsert.isNotEmpty()) collectionDao.upsertPersonAssetLinks(linksToInsert)
                collectionDao.deleteEmptyUnverifiedLocalPersons()
            }
        }

        // Phase B: Consolidate fragmented unnamed local clusters that strongly match one another.
        val refreshedPersons = collectionDao.getAllPersons()
        val refreshedMap = refreshedPersons.associateBy { it.id }
        val localRemaining = buildPrototypeMap(
            personById = refreshedMap,
            includeUnnamedLocal = true,
            config = config,
            rootOf = ::rootOf
        )
        if (localRemaining.size >= 2) {
            for ((subj, ver) in subjectsAndVers) {
                val mergeThresh = ClusterMatchingEngine.localClusterMergeThreshold(subj, ver)
                val clusters = localRemaining.values
                    .filter { it.subjectKind == subj }
                    .sortedByDescending { it.vectors.size + it.priorityVectors.size }
                val absorbed = mutableSetOf<String>()
                for (i in clusters.indices) {
                    val dst = clusters[i]
                    if (dst.personId in absorbed) continue
                    for (j in i + 1 until clusters.size) {
                        val src = clusters[j]
                        if (src.personId in absorbed) continue
                        val sim = ClusterMatchingEngine.pairSimilarity(dst, src)
                        if (sim >= mergeThresh) {
                            absorbed += src.personId
                            database.withTransaction {
                                aiDao.reassignAutoFacesFromPerson(src.personId, dst.personId)
                                collectionDao.migrateAutoPersonLinks(src.personId, dst.personId)
                                collectionDao.deleteAutoLinksForPerson(src.personId)
                            }
                            dst.vectors.addAll(src.vectors.take(6))
                            anyChange = true
                        }
                    }
                }
            }
            if (anyChange) {
                database.withTransaction {
                    collectionDao.deleteEmptyUnverifiedLocalPersons()
                }
            }
        }
        return anyChange
    }

    suspend fun renameLocalOrCloudPerson(personId: String, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val trimmed = newName.trim()
            if (trimmed.isEmpty()) return@withContext Result.failure(IllegalArgumentException("名称不能为空"))
            database.withTransaction {
                collectionDao.updatePersonNameAndVerify(personId, trimmed)
            }
            // Naming a cluster turns it into an active named person: sweep other matching clusters immediately.
            clusterMutex.withLock {
                consolidateClustersLocked(activeConfigProvider())
            }
            onDataChanged()
            Result.success(Unit)
        }

    /**
     * Marks an asset as "Not [personId]", permanently blocking future AI/CloudKit re-association,
     * absorbing the vector as a hard negative for [personId], and re-matching detached faces.
     */
    suspend fun rejectAssetFromPerson(personId: String, assetIds: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (assetIds.isEmpty()) return@withContext Result.success(Unit)
            val allPersons = collectionDao.getAllPersons()
            val matchingAliases = allPersons
                .filter { it.id == personId || it.mergeTargetId == personId }
                .map { it.id }
                .distinct()

            val orphanedFaces = mutableListOf<PhotoDetectedFaceEntity>()
            database.withTransaction {
                val now = System.currentTimeMillis()
                val rejections = assetIds.map { assetId ->
                    PhotoPersonRejectionEntity(personId = personId, assetId = assetId, rejectedAt = now)
                }
                aiDao.upsertRejections(rejections)

                for (assetId in assetIds) {
                    for (pid in matchingAliases) {
                        collectionDao.deletePersonAssetLink(pid, assetId)
                    }
                    val assetFaces = aiDao.getFacesForAsset(assetId)
                    for (f in assetFaces) {
                        if (f.assignedPersonId != null && f.assignedPersonId in matchingAliases) {
                            val rej = ClusterMatchingEngine.parseRejectedSet(f.rejectedPersonIds)
                            rej.add(personId)
                            val reset = f.copy(
                                assignedPersonId = null,
                                manualOverride = PhotoAiFlags.MANUAL_AUTO,
                                rejectedPersonIds = ClusterMatchingEngine.formatRejectedSet(rej)
                            )
                            orphanedFaces += reset
                        }
                    }
                }
                if (orphanedFaces.isNotEmpty()) {
                    aiDao.upsertDetectedFaces(orphanedFaces)
                }
            }

            if (orphanedFaces.isNotEmpty()) {
                assignDetectedFaces(orphanedFaces, activeConfigProvider())
            }
            onDataChanged()
            Result.success(Unit)
        }

    /**
     * Moves specific assets (or a single detected face) to [targetPersonId] with `MANUAL_LOCKED` priority,
     * adds hard negatives on [sourcePersonId], and immediately runs self-learning backfill to pull similar
     * unnamed clusters into [targetPersonId].
     */
    suspend fun reassignAssetsToPerson(
        assetIds: List<String>,
        sourcePersonId: String?,
        targetPersonId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (assetIds.isEmpty()) return@withContext Result.success(Unit)
        database.withTransaction {
            val now = System.currentTimeMillis()
            if (!sourcePersonId.isNullOrBlank() && sourcePersonId != targetPersonId) {
                aiDao.upsertRejections(
                    assetIds.map { PhotoPersonRejectionEntity(sourcePersonId, it, now) }
                )
            }
            val updatedFaces = mutableListOf<PhotoDetectedFaceEntity>()
            val newLinks = mutableListOf<PhotoPersonAssetEntity>()
            for (assetId in assetIds) {
                if (!sourcePersonId.isNullOrBlank() && sourcePersonId != targetPersonId) {
                    collectionDao.deletePersonAssetLink(sourcePersonId, assetId)
                }
                val assetFaces = aiDao.getFacesForAsset(assetId)
                val targets = assetFaces.filter {
                    sourcePersonId == null || it.assignedPersonId == sourcePersonId
                }
                for (f in targets) {
                    val rej = ClusterMatchingEngine.parseRejectedSet(f.rejectedPersonIds)
                    if (!sourcePersonId.isNullOrBlank() && sourcePersonId != targetPersonId) {
                        rej.add(sourcePersonId)
                    }
                    updatedFaces += f.copy(
                        assignedPersonId = targetPersonId,
                        manualOverride = PhotoAiFlags.MANUAL_LOCKED,
                        rejectedPersonIds = ClusterMatchingEngine.formatRejectedSet(rej)
                    )
                }
                newLinks += PhotoPersonAssetEntity(
                    personId = targetPersonId,
                    assetId = assetId,
                    sourceKind = PERSON_SOURCE_LOCAL_AI
                )
            }
            if (updatedFaces.isNotEmpty()) aiDao.upsertDetectedFaces(updatedFaces)
            if (newLinks.isNotEmpty()) collectionDao.upsertPersonAssetLinks(newLinks)
        }
        clusterMutex.withLock {
            consolidateClustersLocked(activeConfigProvider())
        }
        onDataChanged()
        Result.success(Unit)
    }

    suspend fun mergePersonsLocally(sourcePersonId: String, targetPersonId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (sourcePersonId == targetPersonId) return@withContext Result.success(Unit)
            database.withTransaction {
                aiDao.reassignAllFacesFromPerson(sourcePersonId, targetPersonId)
                collectionDao.migratePersonLinks(sourcePersonId, targetPersonId)
                collectionDao.deleteAllLinksForPerson(sourcePersonId)
                collectionDao.markPersonMerged(sourcePersonId, targetPersonId)
            }
            // Newly absorbed MANUAL_LOCKED poses allow pulling additional unnamed fragments into target.
            clusterMutex.withLock {
                consolidateClustersLocked(activeConfigProvider())
            }
            onDataChanged()
            Result.success(Unit)
        }

    suspend fun dismissPersonAsNonPerson(personId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            database.withTransaction {
                aiDao.dismissFacesForPerson(personId)
                collectionDao.deleteAllLinksForPerson(personId)
                collectionDao.markPersonDismissed(personId)
            }
            onDataChanged()
            Result.success(Unit)
        }

    suspend fun rebuildAllClusters(
        enableFace: Boolean = true,
        enablePet: Boolean = false,
        tier: AiVisionTier = activeConfigProvider().tier,
        useDinoV2: Boolean = activeConfigProvider().useDinoV2Pets
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val config = ActiveVisionConfig(tier = tier, useDinoV2Pets = useDinoV2)
        if (enableFace || enablePet) {
            runCatching {
                seedCloudAnchorsIfNeeded(
                    enableFace = enableFace,
                    enablePet = enablePet,
                    tier = tier,
                    useDinoV2 = useDinoV2,
                    consolidateAfterSeed = false
                )
            }
        }
        clusterMutex.withLock {
            database.withTransaction {
                collectionDao.clearAllLocalAiPersonAssets()
                aiDao.resetAutoAssignments()
            }
            val humanFaces = aiDao.getUnassignedFacesBySubjectAndModelVer(PhotoAiFlags.SUBJECT_HUMAN, config.humanModelVer) +
                aiDao.getAssignedFacesBySubjectAndModelVer(PhotoAiFlags.SUBJECT_HUMAN, config.humanModelVer)
            val petFaces = aiDao.getUnassignedFacesBySubjectAndModelVer(PhotoAiFlags.SUBJECT_PET, config.petModelVer) +
                aiDao.getAssignedFacesBySubjectAndModelVer(PhotoAiFlags.SUBJECT_PET, config.petModelVer)
            val allFaces = (humanFaces + petFaces)
                .filter { it.assetId != SEED_ASSET_ID }
                .distinctBy { it.faceId }
            assignFacesLocked(allFaces, config)
            consolidateClustersLocked(config)
        }
        onDataChanged()
        Result.success(Unit)
    }

    private suspend fun buildPrototypeMap(
        personById: Map<String, PhotoPersonEntity>,
        includeUnnamedLocal: Boolean,
        config: ActiveVisionConfig,
        rootOf: (String) -> String
    ): MutableMap<String, ClusterPersonPrototype> {
        val map = mutableMapOf<String, ClusterPersonPrototype>()
        val subjectsAndVers = listOf(
            PhotoAiFlags.SUBJECT_HUMAN to config.humanModelVer,
            PhotoAiFlags.SUBJECT_PET to config.petModelVer
        )

        val allRejections = aiDao.getAllRejections()
        val rejectedAssetsByPerson = mutableMapOf<String, MutableSet<String>>()
        for (r in allRejections) {
            rejectedAssetsByPerson.getOrPut(rootOf(r.personId)) { mutableSetOf() }.add(r.assetId)
        }

        for ((subj, modelVer) in subjectsAndVers) {
            val threshold = ClusterMatchingEngine.matchThreshold(subj, modelVer)
            val assigned = aiDao.getAssignedFacesBySubjectAndModelVer(subj, modelVer)
            val rejectedFacesAtVer = aiDao.getFacesWithAnyRejection(modelVer).filter { it.subjectKind == subj }
            val allFacesByAsset = aiDao.getFacesBySubjectAndModelVer(subj, modelVer).groupBy { it.assetId }

            // Group positive vectors per root person into priority (MANUAL_LOCKED / Seed) vs auto.
            data class GroupAcc(
                val locked: MutableList<FloatArray> = mutableListOf(),
                val seeds: MutableList<FloatArray> = mutableListOf(),
                val auto: MutableList<Pair<Float, FloatArray>> = mutableListOf()
            )
            val accByPerson = mutableMapOf<String, GroupAcc>()
            for (face in assigned) {
                val rawPid = face.assignedPersonId ?: continue
                val pid = rootOf(rawPid)
                val person = personById[pid] ?: continue
                val isNamed = person.verifiedType == 1 && (person.displayName.isNotBlank() || person.fullName.isNotBlank())
                if (!includeUnnamedLocal && !isNamed) continue
                if (includeUnnamedLocal && (person.sourceKind != PERSON_SOURCE_LOCAL_AI || person.verifiedType != 0)) continue

                val vec = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(face.embeddingBlob))
                if (vec.isEmpty()) continue
                val acc = accByPerson.getOrPut(pid) { GroupAcc() }
                when {
                    face.assetId == SEED_ASSET_ID -> acc.seeds += vec
                    face.manualOverride == PhotoAiFlags.MANUAL_LOCKED -> acc.locked += vec
                    face.qualityScore >= 0.30f -> acc.auto += face.qualityScore to vec
                }
            }

            // Build hard-negative vectors per named person from "Not xxx" actions.
            val negsByPerson = mutableMapOf<String, MutableList<FloatArray>>()
            if (!includeUnnamedLocal) {
                for (rf in rejectedFacesAtVer) {
                    val vec = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(rf.embeddingBlob))
                    if (vec.isEmpty()) continue
                    for (rejRaw in ClusterMatchingEngine.parseRejectedSet(rf.rejectedPersonIds)) {
                        val pid = rootOf(rejRaw)
                        val list = negsByPerson.getOrPut(pid) { mutableListOf() }
                        if (list.size < ClusterMatchingEngine.MAX_NEGATIVE_PROTOTYPES) {
                            list += vec
                        }
                    }
                }
                for ((pid, rejectedAssets) in rejectedAssetsByPerson) {
                    val list = negsByPerson.getOrPut(pid) { mutableListOf() }
                    for (aid in rejectedAssets) {
                        if (list.size >= ClusterMatchingEngine.MAX_NEGATIVE_PROTOTYPES) break
                        val facesOnAsset = allFacesByAsset[aid].orEmpty()
                        if (facesOnAsset.size == 1) {
                            val vec = CompactVectorStore.l2Normalize(
                                ClusterMatchingEngine.bytesToFloats(facesOnAsset.first().embeddingBlob)
                            )
                            if (vec.isNotEmpty()) list += vec
                        }
                    }
                }
            }

            for ((pid, acc) in accByPerson) {
                val orderedPriority = acc.locked + acc.seeds
                val orderedAuto = acc.auto.sortedByDescending { it.first }.map { it.second }
                val (keptPriority, diverseAuto) = ClusterMatchingEngine.selectDiversePrototypes(
                    priorityVectors = orderedPriority,
                    autoVectors = orderedAuto,
                    minCoherence = threshold * 0.80f
                )
                val negs = negsByPerson[pid].orEmpty()
                val centroid = ClusterMatchingEngine.computeAdaptiveCentroid(keptPriority, diverseAuto, negs)
                map[pid] = ClusterPersonPrototype(
                    personId = pid,
                    subjectKind = subj,
                    vectors = diverseAuto.toMutableList(),
                    priorityVectors = keptPriority.toMutableList(),
                    negativeVectors = negs.toMutableList(),
                    adaptiveCentroid = centroid
                )
            }
        }
        return map
    }

    private fun downloadCropBitmap(urlStr: String): Bitmap? = try {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "AClouDroid")
        }
        try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            } else null
        } finally {
            conn.disconnect()
        }
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val TAG = "AiPersonClusterer"
        const val SEED_ASSET_ID = "__SEED__"
        const val LOCAL_PERSON_PREFIX = "__LOCAL_"
        private const val SEED_BBOX_V4 = "{\"v\":4}"
        private fun seedFaceId(personId: String): String = "__SEED_$personId"
    }
}
