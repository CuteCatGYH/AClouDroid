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
import app.acloudroid.qwq.util.AppleUrlPolicy
import app.acloudroid.qwq.util.BoundedBitmapDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

enum class PersonReferenceSource {
    CLOUD_SEED,
    MANUAL,
    AUTO
}

data class PersonReferenceItem(
    val faceId: String,
    val assetId: String,
    val source: PersonReferenceSource,
    val avatarPath: String?,
    val cloudCropUrl: String?,
    val cloudCropId: String?,
    val qualityScore: Float,
    val frontalScore: Float?,
    val similarityToAnchor: Float?
)

data class PersonReferenceSnapshot(
    val personId: String,
    val items: List<PersonReferenceItem>,
    val hasExcludedCloudSeed: Boolean
)

enum class PersonReviewKind {
    NEAR_MISS_UNASSIGNED,
    LOW_CONFIDENCE_MEMBER
}

data class PersonReviewCandidate(
    val faceId: String,
    val assetId: String,
    val sourcePersonId: String?,
    val avatarPath: String?,
    val kind: PersonReviewKind,
    val similarity: Float
)

data class ClusterPersonPrototype(
    val personId: String,
    val subjectKind: Int,
    val vectors: MutableList<FloatArray>,
    val priorityVectors: MutableList<FloatArray> = mutableListOf(),
    val negativeVectors: MutableList<FloatArray> = mutableListOf(),
    var adaptiveCentroid: FloatArray? = null
)

/**
 * Pure-Kotlin anti-drift matching & clustering core (fully unit-testable on JVM).
 *
 * Key invariants:
 * - Auto-selected references require high quality + frontal pose + direct high cosine similarity
 *   against core anchors (no transitive chain drift).
 * - Matching balances best-prototype match and adaptive centroid with hard anchor/centroid floors
 *   so a single outlier prototype can never hijack a person's album.
 * - Unnamed cluster consolidation uses strict centroid + majority consensus rather than
 *   single-vote absorption or single-linkage chaining.
 */
internal object ClusterMatchingEngine {
    const val HUMAN_MATCH_THRESHOLD_V1 = 0.47f
    const val HUMAN_MATCH_THRESHOLD_R50 = 0.45f
    const val HUMAN_MATCH_THRESHOLD_GLINT = 0.43f
    const val HUMAN_MARGIN_THRESHOLD = 0.06f

    const val PET_MATCH_THRESHOLD_SIGLIP2 = 0.72f
    const val PET_MATCH_THRESHOLD_DINOV2 = 0.60f
    const val PET_MARGIN_THRESHOLD = 0.04f

    const val MIN_AUTO_REF_QUALITY_HUMAN = 0.72f
    const val MIN_AUTO_REF_LEGACY_QUALITY_HUMAN = 0.80f
    const val MIN_AUTO_REF_FRONTAL_SCORE = 0.68f
    const val MIN_AUTO_REF_QUALITY_PET = 0.65f
    const val AUTO_REF_DUPLICATE_SIM_CAP = 0.90f

    const val MAX_PROTOTYPES_PER_PERSON = 18
    const val MAX_PRIORITY_PROTOTYPES = 12
    const val MAX_AUTO_PROTOTYPES = 6
    const val MAX_NEGATIVE_PROTOTYPES = 12
    const val PRIORITY_MANUAL_BONUS = 0.02f
    const val HARD_NEGATIVE_CENTROID_PUSH = 0.35f
    const val HARD_NEGATIVE_MARGIN = 0.03f
    const val MIN_CLUSTER_PROMOTION_MAJORITY = 0.70f

    private val FRONTAL_REGEX = Regex("\"frontal\"\\s*:\\s*([-+]?[0-9]*\\.?[0-9]+)")
    private val ORIG_SRC_REGEX = Regex("\"src\"\\s*:\\s*\"orig\"")
    private val X1_REGEX = Regex("\"x1\"\\s*:\\s*([-+]?[0-9]*\\.?[0-9]+)")
    private val Y1_REGEX = Regex("\"y1\"\\s*:\\s*([-+]?[0-9]*\\.?[0-9]+)")
    private val X2_REGEX = Regex("\"x2\"\\s*:\\s*([-+]?[0-9]*\\.?[0-9]+)")
    private val Y2_REGEX = Regex("\"y2\"\\s*:\\s*([-+]?[0-9]*\\.?[0-9]+)")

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

    /**
     * Strict similarity threshold required for an automatically detected face to join a person's
     * reference prototype bank (evaluated directly against core anchors — never transitively).
     */
    fun autoReferenceThreshold(subjectKind: Int, modelVersion: Int): Float =
        if (subjectKind == PhotoAiFlags.SUBJECT_PET) {
            (matchThreshold(subjectKind, modelVersion) + 0.08f).coerceAtMost(0.92f)
        } else {
            (matchThreshold(subjectKind, modelVersion) + 0.11f).coerceAtMost(0.70f)
        }

    fun localClusterMergeThreshold(subjectKind: Int, modelVersion: Int): Float =
        (matchThreshold(subjectKind, modelVersion) + 0.05f).coerceAtMost(0.95f)

    fun hardNegativeFloor(subjectKind: Int, modelVersion: Int): Float =
        (matchThreshold(subjectKind, modelVersion) - 0.06f).coerceAtLeast(0.28f)

    fun extractFrontalScore(bboxJson: String): Float? =
        FRONTAL_REGEX.find(bboxJson)?.groupValues?.getOrNull(1)?.toFloatOrNull()

    fun isOriginalCrop(bboxJson: String): Boolean =
        ORIG_SRC_REGEX.containsMatchIn(bboxJson)

    data class MatchEvaluation(
        val matchedPersonId: String?,
        val bestCandidateId: String?,
        val bestScore: Float,
        val secondScore: Float,
        val isLowConfidence: Boolean
    )

    fun isEligibleAutoReference(
        subjectKind: Int,
        qualityScore: Float,
        bboxJson: String
    ): Boolean {
        if (subjectKind == PhotoAiFlags.SUBJECT_PET) {
            return qualityScore >= MIN_AUTO_REF_QUALITY_PET
        }
        val frontal = extractFrontalScore(bboxJson)
        if (frontal != null) {
            return qualityScore >= MIN_AUTO_REF_QUALITY_HUMAN && frontal >= MIN_AUTO_REF_FRONTAL_SCORE
        }
        // Legacy faces scanned before 5-point frontalScore was stored: require stricter quality
        // plus a reasonable face aspect ratio and minimum normalized box size.
        if (qualityScore < MIN_AUTO_REF_LEGACY_QUALITY_HUMAN) return false
        val x1 = X1_REGEX.find(bboxJson)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: return true
        val y1 = Y1_REGEX.find(bboxJson)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: return true
        val x2 = X2_REGEX.find(bboxJson)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: return true
        val y2 = Y2_REGEX.find(bboxJson)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: return true
        val w = (x2 - x1).coerceAtLeast(0f)
        val h = (y2 - y1).coerceAtLeast(0f)
        if (w < 0.045f || h < 0.045f) return false
        val aspect = w / h
        return aspect in 0.50f..1.35f
    }

    /**
     * Selects up to [maxAuto] high-confidence, non-redundant auto prototypes that ALL remain
     * directly anchored to [priorityVectors] (preventing transitive chain drift).
     *
     * When [priorityVectors] is empty (e.g. an unnamed local cluster), the medoid-like first
     * vector in [autoVectors] acts as the fixed anchor.
     */
    fun selectDiversePrototypes(
        priorityVectors: List<FloatArray>,
        autoVectors: List<FloatArray>,
        minCoherence: Float,
        maxTotal: Int = MAX_PROTOTYPES_PER_PERSON,
        maxPriority: Int = MAX_PRIORITY_PROTOTYPES,
        maxAuto: Int = MAX_AUTO_PROTOTYPES
    ): Pair<List<FloatArray>, List<FloatArray>> {
        val keptPriority = priorityVectors.take(maxPriority)
        val remainingBudget = minOf((maxTotal - keptPriority.size).coerceAtLeast(0), maxAuto)
        if (remainingBudget == 0 || autoVectors.isEmpty()) {
            return keptPriority to emptyList()
        }

        // Fixed anchor set: auto picks are ALWAYS checked against these anchors directly,
        // NEVER chained through previously accepted auto vectors.
        val fixedAnchors: List<FloatArray>
        val candidatePool: List<FloatArray>
        val chosenAuto = mutableListOf<FloatArray>()

        if (keptPriority.isNotEmpty()) {
            fixedAnchors = keptPriority
            candidatePool = autoVectors
        } else {
            val medoidIdx = findMedoidIndex(autoVectors)
            val anchor = autoVectors[medoidIdx]
            fixedAnchors = listOf(anchor)
            chosenAuto += anchor
            candidatePool = autoVectors.filterIndexed { idx, _ -> idx != medoidIdx }
        }

        // Score candidates by direct similarity to fixed anchors, preserving high-confidence frontal shots.
        val scoredCandidates = candidatePool.mapNotNull { cand ->
            val maxAnchorSim = fixedAnchors.maxOfOrNull { cosineNormalized(cand, it) } ?: Float.NEGATIVE_INFINITY
            if (maxAnchorSim < minCoherence) return@mapNotNull null
            cand to maxAnchorSim
        }.sortedByDescending { it.second }

        val selectedAll = (keptPriority + chosenAuto).toMutableList()
        for ((cand, _) in scoredCandidates) {
            if (chosenAuto.size >= remainingBudget) break
            val maxSimToExisting = selectedAll.maxOfOrNull { cosineNormalized(cand, it) } ?: Float.NEGATIVE_INFINITY
            if (maxSimToExisting > AUTO_REF_DUPLICATE_SIM_CAP) continue
            chosenAuto += cand
            selectedAll += cand
        }

        return keptPriority to chosenAuto
    }

    fun findMedoidIndex(vectors: List<FloatArray>): Int {
        if (vectors.size <= 1) return 0
        var bestIdx = 0
        var bestSum = Float.NEGATIVE_INFINITY
        for (i in vectors.indices) {
            var sum = 0f
            for (j in vectors.indices) {
                if (i != j) sum += cosineNormalized(vectors[i], vectors[j])
            }
            if (sum > bestSum) {
                bestSum = sum
                bestIdx = i
            }
        }
        return bestIdx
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
    ): String? = evaluateBestMatchingPerson(
        embedding = embedding,
        subjectKind = subjectKind,
        blockedPersonIds = blockedPersonIds,
        prototypes = prototypes,
        modelVersion = modelVersion
    ).matchedPersonId

    fun evaluateBestMatchingPerson(
        embedding: FloatArray,
        subjectKind: Int,
        blockedPersonIds: Set<String>,
        prototypes: Map<String, ClusterPersonPrototype>,
        modelVersion: Int = 1
    ): MatchEvaluation {
        val threshold = matchThreshold(subjectKind, modelVersion)
        val minMargin = if (subjectKind == PhotoAiFlags.SUBJECT_PET) PET_MARGIN_THRESHOLD else HUMAN_MARGIN_THRESHOLD
        val negFloor = hardNegativeFloor(subjectKind, modelVersion)
        val anchorFloor = (threshold - 0.09f).coerceAtLeast(0.28f)
        val strictCentFloor = (threshold - 0.05f).coerceAtLeast(0.30f)
        val multiAnchorCentFloor = (threshold - 0.14f).coerceAtLeast(0.24f)

        var bestId: String? = null
        var bestScore = Float.NEGATIVE_INFINITY
        var secondScore = Float.NEGATIVE_INFINITY
        var bestRawNearMiss = Float.NEGATIVE_INFINITY
        var bestRawNearMissId: String? = null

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

            val rawCent = proto.adaptiveCentroid?.let { cosineNormalized(embedding, it) } ?: maxPos
            val rawComposite = 0.55f * maxPos + 0.45f * rawCent
            if (rawComposite > bestRawNearMiss) {
                bestRawNearMiss = rawComposite
                bestRawNearMissId = pid
            }

            // Direct anchor floor: prevents matching purely via drifted auto vectors.
            if (proto.priorityVectors.isNotEmpty() && maxPriority < anchorFloor) {
                continue
            }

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
                val centSim = cosineNormalized(embedding, cent)
                // Allow multi-age / multi-angle manually curated anchor banks to match strongly
                // against one anchor even when the combined centroid is spread out.
                val hasStrongMultiAnchorMatch = proto.priorityVectors.size >= 2 && maxPriority >= threshold + 0.04f
                val centFloor = if (hasStrongMultiAnchorMatch) multiAnchorCentFloor else strictCentFloor
                if (centSim < centFloor) continue
                if (hasStrongMultiAnchorMatch) {
                    0.70f * maxPriority + 0.30f * centSim
                } else {
                    0.55f * maxPos + 0.45f * centSim
                }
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

        val ambiguousMargin = bestId != null &&
            bestScore >= threshold &&
            secondScore > (threshold - 0.05f) &&
            (bestScore - secondScore) < minMargin

        val matched = if (bestId == null || bestScore < threshold || ambiguousMargin) null else bestId
        val nearMissFloor = (threshold - if (subjectKind == PhotoAiFlags.SUBJECT_PET) 0.09f else 0.12f).coerceAtLeast(0.26f)
        val lowConfCeiling = threshold + if (subjectKind == PhotoAiFlags.SUBJECT_PET) 0.06f else 0.08f
        val effectiveBest = maxOf(bestScore, bestRawNearMiss)
        val isLowConf = ambiguousMargin ||
            (matched != null && bestScore < lowConfCeiling) ||
            (matched == null && effectiveBest >= nearMissFloor)

        return MatchEvaluation(
            matchedPersonId = matched,
            bestCandidateId = bestId ?: bestRawNearMissId,
            bestScore = effectiveBest,
            secondScore = secondScore,
            isLowConfidence = isLowConf
        )
    }

    /**
     * Centroid-based cluster similarity (replaces single-linkage max similarity to stop
     * snowball chaining across unrelated faces).
     */
    fun clusterCentroidSimilarity(
        a: ClusterPersonPrototype,
        b: ClusterPersonPrototype
    ): Float {
        val ca = a.adaptiveCentroid ?: computeAdaptiveCentroid(a.priorityVectors, a.vectors, emptyList()) ?: return Float.NEGATIVE_INFINITY
        val cb = b.adaptiveCentroid ?: computeAdaptiveCentroid(b.priorityVectors, b.vectors, emptyList()) ?: return Float.NEGATIVE_INFINITY
        return cosineNormalized(ca, cb)
    }

    fun canMergeUnnamedClusters(
        dst: ClusterPersonPrototype,
        src: ClusterPersonPrototype,
        mergeThreshold: Float,
        memberFloor: Float
    ): Boolean {
        val dstCent = dst.adaptiveCentroid ?: computeAdaptiveCentroid(dst.priorityVectors, dst.vectors, emptyList()) ?: return false
        val srcCent = src.adaptiveCentroid ?: computeAdaptiveCentroid(src.priorityVectors, src.vectors, emptyList()) ?: return false
        if (cosineNormalized(dstCent, srcCent) < mergeThreshold) return false

        val srcAll = src.priorityVectors + src.vectors
        if (srcAll.isEmpty()) return false
        val consistent = srcAll.count { cosineNormalized(it, dstCent) >= memberFloor }
        return consistent.toFloat() / srcAll.size >= MIN_CLUSTER_PROMOTION_MAJORITY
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
 * anti-drift prototype curation, user-managed reference photos, and human-in-the-loop backfill.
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
    private val onDemandDetectFacesForAsset: (suspend (assetId: String, config: ActiveVisionConfig) -> List<PhotoDetectedFaceEntity>)? = null,
    private val refineAssetFacesWithOriginal: (suspend (assetId: String, targetFaces: List<PhotoDetectedFaceEntity>, config: ActiveVisionConfig) -> Map<String, PhotoDetectedFaceEntity>)? = null,
    private val generateCoverAvatarFromAsset: (suspend (personId: String, assetId: String, preferredBboxJson: String?) -> String?)? = null,
    private val onDataChanged: () -> Unit = {}
) {
    data class ActiveVisionConfig(
        val tier: AiVisionTier = AiVisionTier.LIGHTWEIGHT,
        val useDinoV2Pets: Boolean = false
    ) {
        val humanModelVer: Int get() = tier.humanModelVer
        val petModelVer: Int get() = if (useDinoV2Pets) PhotoAiFlags.PET_MODEL_VER_DINOV2 else PhotoAiFlags.PET_MODEL_VER_SIGLIP2
    }

    private data class BuiltPrototypeBundle(
        val prototype: ClusterPersonPrototype,
        val priorityFaceIds: List<String>,
        val autoFaceIds: List<String>,
        val autoAnchorSims: Map<String, Float>
    )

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
            // Respect explicit user removal of a cloud seed reference.
            if (seed?.manualOverride == PhotoAiFlags.MANUAL_REF_EXCLUDED) return@filter false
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
        fun rootOf(id: String): String = resolveRootPersonId(id, personById)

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
        val originalRefinedCache = mutableMapOf<String, Map<String, PhotoDetectedFaceEntity>>()
        var originalRefinementsThisPass = 0

        for (rawFace in faces) {
            var face = rawFace
            if (face.assetId == SEED_ASSET_ID) continue
            if (face.manualOverride == PhotoAiFlags.MANUAL_DISMISSED) continue
            val expectedVer = if (face.subjectKind == PhotoAiFlags.SUBJECT_PET) config.petModelVer else config.humanModelVer
            if (face.modelVersion != expectedVer) continue

            if (PhotoAiFlags.isAssignmentPinned(face.manualOverride) && !face.assignedPersonId.isNullOrBlank()) {
                val root = rootOf(face.assignedPersonId)
                newLinks += PhotoPersonAssetEntity(root, face.assetId, PERSON_SOURCE_LOCAL_AI)
                continue
            }

            var emb = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(face.embeddingBlob))
            if (emb.isEmpty()) continue

            val blocked = ClusterMatchingEngine.parseRejectedSet(face.rejectedPersonIds)
                .mapTo(mutableSetOf()) { rootOf(it) }
            dbRejections[face.assetId]?.let { blocked.addAll(it) }

            // 1. Direct 1:1 CloudKit anchor boost: if CloudKit tagged this asset to 1 named person
            // and only 1 subject of this kind was detected, preserve that explicit CloudKit link.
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

            // 2. Match against named/verified iCloud + named local people (strict anti-drift guard).
            //    If confidence is borderline/low and this face came from a thumbnail, automatically
            //    download the full original image to re-crop & re-embed before making the decision.
            if (matchedId == null) {
                val initialEval = ClusterMatchingEngine.evaluateBestMatchingPerson(
                    embedding = emb,
                    subjectKind = face.subjectKind,
                    blockedPersonIds = blocked,
                    prototypes = namedPrototypes,
                    modelVersion = expectedVer
                )
                if (initialEval.isLowConfidence &&
                    !ClusterMatchingEngine.isOriginalCrop(face.bboxJson) &&
                    refineAssetFacesWithOriginal != null &&
                    originalRefinementsThisPass < MAX_ORIGINAL_REFINEMENTS_PER_PASS
                ) {
                    val refiner = refineAssetFacesWithOriginal
                    val refinedMap = originalRefinedCache.getOrPut(face.assetId) {
                        originalRefinementsThisPass++
                        val assetTargets = faces.filter { it.assetId == face.assetId }
                        runCatching {
                            refiner?.invoke(face.assetId, assetTargets, config).orEmpty()
                        }.getOrDefault(emptyMap())
                    }
                    val refined = refinedMap[face.faceId]
                    if (refined != null) {
                        val refinedEmb = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(refined.embeddingBlob))
                        if (refinedEmb.isNotEmpty()) {
                            face = refined
                            emb = refinedEmb
                        }
                    }
                    matchedId = ClusterMatchingEngine.findBestMatchingPerson(
                        embedding = emb,
                        subjectKind = face.subjectKind,
                        blockedPersonIds = blocked,
                        prototypes = namedPrototypes,
                        modelVersion = expectedVer
                    )
                } else {
                    matchedId = initialEval.matchedPersonId
                }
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
                // Only admit a newly matched face into the live runtime auto-reference bank if it
                // passes strict frontal + high-quality + direct high-threshold anchor verification,
                // and upgrade it to a full-original crop before using it as a reference.
                val targetPool = if (namedPrototypes.containsKey(matchedId)) namedPrototypes else localPrototypes
                targetPool[matchedId]?.let { proto ->
                    val autoRefThresh = ClusterMatchingEngine.autoReferenceThreshold(face.subjectKind, expectedVer)
                    val eligibleFrontal = ClusterMatchingEngine.isEligibleAutoReference(
                        subjectKind = face.subjectKind,
                        qualityScore = face.qualityScore,
                        bboxJson = face.bboxJson
                    )
                    if (eligibleFrontal &&
                        proto.vectors.size < ClusterMatchingEngine.MAX_AUTO_PROTOTYPES &&
                        proto.vectors.size + proto.priorityVectors.size < ClusterMatchingEngine.MAX_PROTOTYPES_PER_PERSON
                    ) {
                        val anchorPool = if (proto.priorityVectors.isNotEmpty()) proto.priorityVectors else proto.vectors.take(1)
                        val simToAnchor = anchorPool.maxOfOrNull { ClusterMatchingEngine.cosineNormalized(emb, it) } ?: 0f
                        val existingAll = proto.priorityVectors + proto.vectors
                        val maxDup = existingAll.maxOfOrNull { ClusterMatchingEngine.cosineNormalized(emb, it) } ?: 0f
                        if (simToAnchor >= autoRefThresh && maxDup <= ClusterMatchingEngine.AUTO_REF_DUPLICATE_SIM_CAP) {
                            // Ensure reference face uses an original-resolution crop (never a thumbnail).
                            if (!ClusterMatchingEngine.isOriginalCrop(face.bboxJson) &&
                                refineAssetFacesWithOriginal != null &&
                                namedPrototypes.containsKey(matchedId)
                            ) {
                                val refiner = refineAssetFacesWithOriginal
                                val refinedMap = originalRefinedCache.getOrPut(face.assetId) {
                                    val assetTargets = faces.filter { it.assetId == face.assetId }
                                    runCatching {
                                        refiner?.invoke(face.assetId, assetTargets, config).orEmpty()
                                    }.getOrDefault(emptyMap())
                                }
                                refinedMap[face.faceId]?.let { refined ->
                                    val refinedEmb = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(refined.embeddingBlob))
                                    if (refinedEmb.isNotEmpty()) {
                                        face = refined
                                        emb = refinedEmb
                                    }
                                }
                            }
                            val finalSim = anchorPool.maxOfOrNull { ClusterMatchingEngine.cosineNormalized(emb, it) } ?: 0f
                            val finalEligible = ClusterMatchingEngine.isEligibleAutoReference(
                                subjectKind = face.subjectKind,
                                qualityScore = face.qualityScore,
                                bboxJson = face.bboxJson
                            )
                            if (finalEligible && finalSim >= autoRefThresh) {
                                proto.vectors.add(emb)
                                proto.adaptiveCentroid = ClusterMatchingEngine.computeAdaptiveCentroid(
                                    proto.priorityVectors,
                                    proto.vectors,
                                    proto.negativeVectors
                                )
                            }
                        }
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
     * 1) Sweeps local unnamed clusters against updated named prototypes with strict majority +
     *    centroid consensus (never absorbs an entire cluster from a single stray vote).
     * 2) Consolidates fragmented unnamed local clusters via centroid + member consistency
     *    (never single-linkage max chaining).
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
        fun rootOf(id: String): String = resolveRootPersonId(id, personById)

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
                val perFaceMatch = mutableMapOf<String, String>()
                val voteCounts = mutableMapOf<String, Int>()
                val clusterVecs = mutableListOf<FloatArray>()
                val combinedBlocked = mutableSetOf<String>()

                for (f in clusterFaces) {
                    val emb = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(f.embeddingBlob))
                    if (emb.isEmpty()) continue
                    clusterVecs += emb
                    val blocked = ClusterMatchingEngine.parseRejectedSet(f.rejectedPersonIds)
                        .mapTo(mutableSetOf()) { rootOf(it) }
                    rejectionsByAsset[f.assetId]?.let { blocked.addAll(it) }
                    combinedBlocked.addAll(blocked)

                    val match = ClusterMatchingEngine.findBestMatchingPerson(
                        embedding = emb,
                        subjectKind = subj,
                        blockedPersonIds = blocked,
                        prototypes = namedPrototypes,
                        modelVersion = ver
                    )
                    if (match != null) {
                        perFaceMatch[f.faceId] = match
                        voteCounts[match] = (voteCounts[match] ?: 0) + 1
                    }
                }
                if (voteCounts.isEmpty()) continue

                val topNamed = voteCounts.maxByOrNull { it.value }!!
                val ratio = topNamed.value.toFloat() / clusterFaces.size.coerceAtLeast(1)
                val clusterCentroid = ClusterMatchingEngine.computeAdaptiveCentroid(
                    priorityVectors = emptyList(),
                    autoVectors = clusterVecs,
                    negativeVectors = emptyList()
                )
                val centroidMatch = clusterCentroid?.let { cent ->
                    ClusterMatchingEngine.findBestMatchingPerson(
                        embedding = cent,
                        subjectKind = subj,
                        blockedPersonIds = combinedBlocked,
                        prototypes = namedPrototypes,
                        modelVersion = ver
                    )
                }

                // Promote whole cluster ONLY when >=70% of faces agree AND the cluster centroid
                // itself matches the same named person. Otherwise migrate only individual verified faces.
                val promoteWholeCluster = ratio >= ClusterMatchingEngine.MIN_CLUSTER_PROMOTION_MAJORITY &&
                    centroidMatch == topNamed.key

                for (f in clusterFaces) {
                    val targetPid = if (promoteWholeCluster) topNamed.key else perFaceMatch[f.faceId]
                    if (targetPid == null) continue
                    val blocked = ClusterMatchingEngine.parseRejectedSet(f.rejectedPersonIds)
                        .mapTo(mutableSetOf()) { rootOf(it) }
                    rejectionsByAsset[f.assetId]?.let { blocked.addAll(it) }
                    if (targetPid in blocked) continue
                    facesToUpdate += f.copy(assignedPersonId = targetPid)
                    assetsToDeleteLinks += clusterId to f.assetId
                    linksToInsert += PhotoPersonAssetEntity(
                        personId = targetPid,
                        assetId = f.assetId,
                        sourceKind = PERSON_SOURCE_LOCAL_AI
                    )
                    anyChange = true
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

        // Phase B: Consolidate fragmented unnamed local clusters using strict centroid + member consensus.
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
                val memberFloor = ClusterMatchingEngine.matchThreshold(subj, ver)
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
                        if (ClusterMatchingEngine.canMergeUnnamedClusters(dst, src, mergeThresh, memberFloor)) {
                            absorbed += src.personId
                            database.withTransaction {
                                aiDao.reassignAutoFacesFromPerson(src.personId, dst.personId)
                                collectionDao.migrateAutoPersonLinks(src.personId, dst.personId)
                                collectionDao.deleteAutoLinksForPerson(src.personId)
                            }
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

    /**
     * Renames a local or cloud person. When naming an unnamed local cluster that does not yet have
     * any explicit reference anchors, automatically promotes its cleanest central frontal faces
     * (1..3) to `MANUAL_REFERENCE` so later manual moves of blurry clips can never hijack the anchor.
     */
    suspend fun renameLocalOrCloudPerson(personId: String, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val trimmed = newName.trim()
            if (trimmed.isEmpty()) return@withContext Result.failure(IllegalArgumentException("名称不能为空"))
            val config = activeConfigProvider()
            database.withTransaction {
                collectionDao.updatePersonNameAndVerify(personId, trimmed)
                bootstrapReferencesForLocalPersonLocked(personId, config)
            }
            clusterMutex.withLock {
                consolidateClustersLocked(config)
            }
            onDataChanged()
            Result.success(Unit)
        }

    /**
     * Returns the exact reference photos currently used by the clustering engine for [personId]
     * (Cloud seed, manual user references, and auto-selected high-confidence frontal references).
     */
    suspend fun getPersonReferences(
        personId: String,
        config: ActiveVisionConfig = activeConfigProvider()
    ): PersonReferenceSnapshot = withContext(Dispatchers.IO) {
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val rootPerson = personById[rootPid]
        val matchingIds = allPersons.filter { resolveRootPersonId(it.id, personById) == rootPid }.map { it.id }
        val personFaces = if (matchingIds.isEmpty()) emptyList() else aiDao.getAllFacesForPersonsChunked(matchingIds)
        val faceById = personFaces.associateBy { it.faceId }

        val seedFace = personFaces.firstOrNull { it.assetId == SEED_ASSET_ID }
        val hasExcludedCloudSeed = seedFace?.manualOverride == PhotoAiFlags.MANUAL_REF_EXCLUDED

        val isNamed = rootPerson != null &&
            rootPerson.verifiedType == 1 &&
            (rootPerson.displayName.isNotBlank() || rootPerson.fullName.isNotBlank())
        val bundles = buildPrototypeBundles(
            personById = personById,
            includeUnnamedLocal = !isNamed,
            config = config,
            rootOf = { resolveRootPersonId(it, personById) }
        )
        val bundle = bundles[rootPid]
        val items = mutableListOf<PersonReferenceItem>()

        if (bundle != null) {
            for (fid in bundle.priorityFaceIds) {
                val f = faceById[fid] ?: continue
                val isSeed = f.assetId == SEED_ASSET_ID
                items += PersonReferenceItem(
                    faceId = f.faceId,
                    assetId = f.assetId,
                    source = if (isSeed) PersonReferenceSource.CLOUD_SEED else PersonReferenceSource.MANUAL,
                    avatarPath = f.avatarPath,
                    cloudCropUrl = if (isSeed) rootPerson?.faceCropUrl else null,
                    cloudCropId = if (isSeed) rootPerson?.faceCropId else null,
                    qualityScore = f.qualityScore,
                    frontalScore = if (isSeed) 1.0f else ClusterMatchingEngine.extractFrontalScore(f.bboxJson),
                    similarityToAnchor = 1.0f
                )
            }
            for (fid in bundle.autoFaceIds) {
                val f = faceById[fid] ?: continue
                items += PersonReferenceItem(
                    faceId = f.faceId,
                    assetId = f.assetId,
                    source = PersonReferenceSource.AUTO,
                    avatarPath = f.avatarPath,
                    cloudCropUrl = null,
                    cloudCropId = null,
                    qualityScore = f.qualityScore,
                    frontalScore = ClusterMatchingEngine.extractFrontalScore(f.bboxJson),
                    similarityToAnchor = bundle.autoAnchorSims[fid]
                )
            }
        }
        PersonReferenceSnapshot(
            personId = rootPid,
            items = items,
            hasExcludedCloudSeed = hasExcludedCloudSeed
        )
    }

    /**
     * Collects borderline candidates for a named person's "Is this xxx?" review banner:
     * 1) `LOW_CONFIDENCE_MEMBER`: auto-assigned faces currently in this person with low confidence.
     * 2) `NEAR_MISS_UNASSIGNED`: unassigned or unnamed-cluster faces similar to this person that
     *    narrowly missed the strict auto-match threshold.
     */
    suspend fun getReviewCandidatesForPerson(
        personId: String,
        limit: Int = 20,
        config: ActiveVisionConfig = activeConfigProvider()
    ): List<PersonReviewCandidate> = withContext(Dispatchers.IO) {
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val rootPerson = personById[rootPid] ?: return@withContext emptyList()
        val isNamed = rootPerson.verifiedType == 1 &&
            (rootPerson.displayName.isNotBlank() || rootPerson.fullName.isNotBlank())
        if (!isNamed) return@withContext emptyList()

        val bundles = buildPrototypeBundles(
            personById = personById,
            includeUnnamedLocal = false,
            config = config,
            rootOf = { resolveRootPersonId(it, personById) }
        )
        val bundle = bundles[rootPid] ?: return@withContext emptyList()
        val proto = bundle.prototype
        val subj = proto.subjectKind
        val modelVer = if (subj == PhotoAiFlags.SUBJECT_PET) config.petModelVer else config.humanModelVer
        val threshold = ClusterMatchingEngine.matchThreshold(subj, modelVer)
        val nearMissFloor = (threshold - if (subj == PhotoAiFlags.SUBJECT_PET) 0.10f else 0.12f).coerceAtLeast(0.26f)
        val lowConfCeiling = threshold + if (subj == PhotoAiFlags.SUBJECT_PET) 0.06f else 0.09f

        val rejectedAssetIds = aiDao.getAllRejections()
            .filter { resolveRootPersonId(it.personId, personById) == rootPid }
            .mapTo(mutableSetOf()) { it.assetId }

        val allSubjFaces = aiDao.getFacesBySubjectAndModelVer(subj, modelVer)
        val lowConfList = mutableListOf<Pair<PersonReviewCandidate, FloatArray>>()
        val nearMissList = mutableListOf<Pair<PersonReviewCandidate, FloatArray>>()

        for (face in allSubjFaces) {
            if (face.assetId == SEED_ASSET_ID) continue
            if (face.manualOverride != PhotoAiFlags.MANUAL_AUTO) continue
            if (face.assetId in rejectedAssetIds) continue
            val faceRejected = ClusterMatchingEngine.parseRejectedSet(face.rejectedPersonIds)
                .any { resolveRootPersonId(it, personById) == rootPid }
            if (faceRejected) continue

            val emb = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(face.embeddingBlob))
            if (emb.isEmpty()) continue

            val assignedRoot = face.assignedPersonId?.let { resolveRootPersonId(it, personById) }
            val assignedPerson = assignedRoot?.let { personById[it] }
            val isAlreadyMember = assignedRoot == rootPid
            val isOtherNamed = assignedPerson != null &&
                assignedRoot != rootPid &&
                assignedPerson.verifiedType == 1 &&
                (assignedPerson.displayName.isNotBlank() || assignedPerson.fullName.isNotBlank())
            if (isOtherNamed) continue

            val maxPri = proto.priorityVectors.maxOfOrNull { ClusterMatchingEngine.cosineNormalized(emb, it) }
            val maxPos = (proto.priorityVectors + proto.vectors)
                .maxOfOrNull { ClusterMatchingEngine.cosineNormalized(emb, it) }
                ?: continue
            val centSim = proto.adaptiveCentroid?.let { ClusterMatchingEngine.cosineNormalized(emb, it) } ?: maxPos
            val score = 0.55f * maxPos + 0.45f * centSim

            if (isAlreadyMember) {
                val anchorWeak = maxPri != null && maxPri < threshold + 0.03f
                if (score < lowConfCeiling || anchorWeak) {
                    lowConfList += PersonReviewCandidate(
                        faceId = face.faceId,
                        assetId = face.assetId,
                        sourcePersonId = assignedRoot,
                        avatarPath = face.avatarPath,
                        kind = PersonReviewKind.LOW_CONFIDENCE_MEMBER,
                        similarity = score
                    ) to emb
                }
            } else {
                if (face.qualityScore < 0.48f) continue
                if (score >= nearMissFloor) {
                    nearMissList += PersonReviewCandidate(
                        faceId = face.faceId,
                        assetId = face.assetId,
                        sourcePersonId = assignedRoot,
                        avatarPath = face.avatarPath,
                        kind = PersonReviewKind.NEAR_MISS_UNASSIGNED,
                        similarity = score
                    ) to emb
                }
            }
        }

        // Most uncertain members first (lowest score), closest near-misses first (highest score).
        lowConfList.sortBy { it.first.similarity }
        nearMissList.sortByDescending { it.first.similarity }

        // Deduplicate bursts so the user reviews distinct faces instead of 10 identical frames.
        fun pickDiverse(src: List<Pair<PersonReviewCandidate, FloatArray>>, maxCount: Int): List<PersonReviewCandidate> {
            val out = mutableListOf<PersonReviewCandidate>()
            val keptVecs = mutableListOf<FloatArray>()
            val seenAssets = mutableSetOf<String>()
            for ((cand, vec) in src) {
                if (out.size >= maxCount) break
                if (!seenAssets.add(cand.assetId)) continue
                if (keptVecs.any { ClusterMatchingEngine.cosineNormalized(vec, it) > 0.92f }) continue
                out += cand
                keptVecs += vec
            }
            return out
        }

        val half = (limit / 2).coerceAtLeast(1)
        val pickedLow = pickDiverse(lowConfList, half)
        val pickedNear = pickDiverse(nearMissList, limit - pickedLow.size)
        val extraLow = if (pickedLow.size + pickedNear.size < limit) {
            pickDiverse(lowConfList, limit - pickedNear.size)
        } else {
            pickedLow
        }

        // Interleave low-confidence checks and near-miss discoveries cleanly.
        val merged = mutableListOf<PersonReviewCandidate>()
        var i = 0
        var j = 0
        while (merged.size < limit && (i < extraLow.size || j < pickedNear.size)) {
            if (j < pickedNear.size) merged += pickedNear[j++]
            if (merged.size < limit && i < extraLow.size) merged += extraLow[i++]
        }
        merged
    }

    /**
     * Handles the user tapping ✓ ("Yes, this is [personId]") on a review banner candidate.
     * Pins the face to [personId] as `MANUAL_LOCKED` (never marks it as an explicit "Manual"
     * reference — only strict high-confidence frontal faces will enter "Auto" references, while
     * explicit "Manual" references come solely from user "Add / Set as reference" actions).
     */
    suspend fun confirmReviewCandidate(
        personId: String,
        candidate: PersonReviewCandidate
    ): Result<Unit> = withContext(Dispatchers.IO) {
        var face = aiDao.getFaceById(candidate.faceId)
            ?: return@withContext Result.failure(IllegalArgumentException("未找到人脸记录"))
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val config = activeConfigProvider()

        // If this confirmed face is eligible to become an auto-selected reference, upgrade its crop
        // from the original photo so auto references stay strictly original-resolution.
        if (face.assetId != SEED_ASSET_ID &&
            !ClusterMatchingEngine.isOriginalCrop(face.bboxJson) &&
            ClusterMatchingEngine.isEligibleAutoReference(face.subjectKind, face.qualityScore, face.bboxJson) &&
            refineAssetFacesWithOriginal != null
        ) {
            val refined = runCatching {
                refineAssetFacesWithOriginal.invoke(face.assetId, listOf(face), config)[face.faceId]
            }.getOrNull()
            if (refined != null) {
                face = refined
            }
        }

        database.withTransaction {
            val oldPid = face.assignedPersonId?.let { resolveRootPersonId(it, personById) }
            if (!oldPid.isNullOrBlank() && oldPid != rootPid) {
                collectionDao.deletePersonAssetLink(oldPid, face.assetId)
            }
            val rej = ClusterMatchingEngine.parseRejectedSet(face.rejectedPersonIds)
            rej.remove(rootPid)
            rej.remove(personId)
            aiDao.deleteRejection(rootPid, face.assetId)
            aiDao.upsertDetectedFaces(
                listOf(
                    face.copy(
                        assignedPersonId = rootPid,
                        manualOverride = PhotoAiFlags.MANUAL_LOCKED,
                        rejectedPersonIds = ClusterMatchingEngine.formatRejectedSet(rej)
                    )
                )
            )
            collectionDao.upsertPersonAssetLinks(
                listOf(PhotoPersonAssetEntity(rootPid, face.assetId, PERSON_SOURCE_LOCAL_AI))
            )
            collectionDao.deleteEmptyUnverifiedLocalPersons()
        }
        if (candidate.kind == PersonReviewKind.NEAR_MISS_UNASSIGNED) {
            clusterMutex.withLock {
                consolidateClustersLocked(config)
            }
        }
        onDataChanged()
        Result.success(Unit)
    }

    /**
     * Handles the user tapping ✕ ("No, not [personId]") on a review banner candidate.
     * Permanently records a hard negative for [personId] and detaches/reassigns if already a member.
     */
    suspend fun rejectReviewCandidate(
        personId: String,
        candidate: PersonReviewCandidate
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val face = aiDao.getFaceById(candidate.faceId)
            ?: return@withContext Result.failure(IllegalArgumentException("未找到人脸记录"))
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val matchingAliases = allPersons
            .filter { resolveRootPersonId(it.id, personById) == rootPid }
            .map { it.id }
            .distinct()

        var detachedFace: PhotoDetectedFaceEntity? = null
        database.withTransaction {
            aiDao.upsertRejections(
                listOf(PhotoPersonRejectionEntity(rootPid, face.assetId, System.currentTimeMillis()))
            )
            val rej = ClusterMatchingEngine.parseRejectedSet(face.rejectedPersonIds)
            rej.add(rootPid)
            val wasMember = face.assignedPersonId != null &&
                resolveRootPersonId(face.assignedPersonId, personById) == rootPid
            if (wasMember) {
                for (pid in matchingAliases) {
                    collectionDao.deletePersonAssetLink(pid, face.assetId)
                }
                val reset = face.copy(
                    assignedPersonId = null,
                    manualOverride = PhotoAiFlags.MANUAL_AUTO,
                    rejectedPersonIds = ClusterMatchingEngine.formatRejectedSet(rej)
                )
                aiDao.upsertDetectedFaces(listOf(reset))
                detachedFace = reset
            } else {
                aiDao.upsertDetectedFaces(
                    listOf(face.copy(rejectedPersonIds = ClusterMatchingEngine.formatRejectedSet(rej)))
                )
            }
        }
        detachedFace?.let { assignDetectedFaces(listOf(it), activeConfigProvider()) }
        onDataChanged()
        Result.success(Unit)
    }

    /**
     * Marks a specific detected face as an explicit user-chosen reference photo for [personId],
     * pins its person assignment, and re-evaluates auto clusters.
     */
    suspend fun addReferenceFace(
        personId: String,
        faceId: String,
        reconcileAfter: Boolean = true
    ): Result<Unit> = withContext(Dispatchers.IO) {
        var face = aiDao.getFaceById(faceId)
            ?: return@withContext Result.failure(IllegalArgumentException("未找到人脸记录"))
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val config = activeConfigProvider()

        // References must always be cropped from the original image rather than a thumbnail.
        if (face.assetId != SEED_ASSET_ID &&
            !ClusterMatchingEngine.isOriginalCrop(face.bboxJson) &&
            refineAssetFacesWithOriginal != null
        ) {
            val refined = runCatching {
                refineAssetFacesWithOriginal.invoke(face.assetId, listOf(face), config)[face.faceId]
            }.getOrNull()
            if (refined != null) {
                face = refined
            }
        }

        database.withTransaction {
            val oldPid = face.assignedPersonId?.let { resolveRootPersonId(it, personById) }
            if (!oldPid.isNullOrBlank() && oldPid != rootPid) {
                collectionDao.deletePersonAssetLink(oldPid, face.assetId)
            }
            val rej = ClusterMatchingEngine.parseRejectedSet(face.rejectedPersonIds)
            rej.remove(rootPid)
            rej.remove(personId)
            aiDao.deleteRejection(rootPid, face.assetId)
            aiDao.upsertDetectedFaces(
                listOf(
                    face.copy(
                        assignedPersonId = rootPid,
                        manualOverride = PhotoAiFlags.MANUAL_REFERENCE,
                        rejectedPersonIds = ClusterMatchingEngine.formatRejectedSet(rej)
                    )
                )
            )
            if (face.assetId != SEED_ASSET_ID) {
                collectionDao.upsertPersonAssetLinks(
                    listOf(PhotoPersonAssetEntity(rootPid, face.assetId, PERSON_SOURCE_LOCAL_AI))
                )
            }
            val person = personById[rootPid]
            if (person != null && person.sourceKind == PERSON_SOURCE_LOCAL_AI && !face.avatarPath.isNullOrBlank()) {
                collectionDao.updatePersonLocalAvatar(rootPid, face.avatarPath)
            }
        }
        if (reconcileAfter) {
            reconcilePersonAutoFaces(rootPid)
        } else {
            onDataChanged()
        }
        Result.success(Unit)
    }

    /**
     * Marks the matching (or highest-quality) face in each asset as a manual reference photo
     * for [personId]. Returns the number of reference faces added.
     */
    suspend fun addReferenceAssets(
        personId: String,
        assetIds: List<String>
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (assetIds.isEmpty()) return@withContext Result.success(0)
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val rootPerson = personById[rootPid]
        val matchingIds = allPersons.filter { resolveRootPersonId(it.id, personById) == rootPid }.map { it.id }
        val existingPersonFaces = if (matchingIds.isEmpty()) emptyList() else aiDao.getAllFacesForPersonsChunked(matchingIds)
        val expectedSubj = inferPersonSubjectKind(rootPerson, existingPersonFaces)
        val config = activeConfigProvider()
        val distinctAssetIds = assetIds.distinct()

        // If the user picked a photo that hasn't been scanned yet (or was skipped by screenshot
        // filtering), run on-demand detection from the full original right now. If existing faces
        // came from a thumbnail, upgrade them to an original-resolution crop before saving as ref.
        for (assetId in distinctAssetIds) {
            val existing = aiDao.getFacesForAsset(assetId).filter { f ->
                if (f.manualOverride == PhotoAiFlags.MANUAL_DISMISSED) return@filter false
                val reqVer = if (f.subjectKind == PhotoAiFlags.SUBJECT_PET) config.petModelVer else config.humanModelVer
                f.modelVersion == reqVer && f.subjectKind == expectedSubj
            }
            if (existing.isEmpty() && onDemandDetectFacesForAsset != null) {
                runCatching { onDemandDetectFacesForAsset.invoke(assetId, config) }
            } else if (existing.isNotEmpty() &&
                existing.none { ClusterMatchingEngine.isOriginalCrop(it.bboxJson) } &&
                refineAssetFacesWithOriginal != null
            ) {
                val refinedMap = runCatching {
                    refineAssetFacesWithOriginal.invoke(assetId, existing, config)
                }.getOrDefault(emptyMap())
                if (refinedMap.isNotEmpty()) {
                    aiDao.upsertDetectedFaces(refinedMap.values.toList())
                }
            }
        }

        var added = 0
        database.withTransaction {
            val updatedFaces = mutableListOf<PhotoDetectedFaceEntity>()
            val newLinks = mutableListOf<PhotoPersonAssetEntity>()
            var latestAvatar: String? = null

            for (assetId in distinctAssetIds) {
                val faces = aiDao.getFacesForAsset(assetId).filter { f ->
                    if (f.manualOverride == PhotoAiFlags.MANUAL_DISMISSED) return@filter false
                    val reqVer = if (f.subjectKind == PhotoAiFlags.SUBJECT_PET) config.petModelVer else config.humanModelVer
                    f.modelVersion == reqVer
                }
                if (faces.isEmpty()) continue
                val chosen = faces.firstOrNull {
                    it.subjectKind == expectedSubj &&
                        it.assignedPersonId != null &&
                        resolveRootPersonId(it.assignedPersonId, personById) == rootPid
                } ?: faces.firstOrNull {
                    it.assignedPersonId != null && resolveRootPersonId(it.assignedPersonId, personById) == rootPid
                } ?: faces.filter { it.subjectKind == expectedSubj }.maxByOrNull { it.qualityScore }
                    ?: if ((rootPerson?.detectionType ?: 0) == 0 && existingPersonFaces.isEmpty()) {
                        faces.maxByOrNull { it.qualityScore }
                    } else {
                        null
                    }
                    ?: continue

                val oldPid = chosen.assignedPersonId?.let { resolveRootPersonId(it, personById) }
                if (!oldPid.isNullOrBlank() && oldPid != rootPid) {
                    collectionDao.deletePersonAssetLink(oldPid, assetId)
                }
                val rej = ClusterMatchingEngine.parseRejectedSet(chosen.rejectedPersonIds)
                rej.remove(rootPid)
                rej.remove(personId)
                aiDao.deleteRejection(rootPid, assetId)

                updatedFaces += chosen.copy(
                    assignedPersonId = rootPid,
                    manualOverride = PhotoAiFlags.MANUAL_REFERENCE,
                    rejectedPersonIds = ClusterMatchingEngine.formatRejectedSet(rej)
                )
                newLinks += PhotoPersonAssetEntity(rootPid, assetId, PERSON_SOURCE_LOCAL_AI)
                if (!chosen.avatarPath.isNullOrBlank()) latestAvatar = chosen.avatarPath
                added++
            }
            if (updatedFaces.isNotEmpty()) aiDao.upsertDetectedFaces(updatedFaces)
            if (newLinks.isNotEmpty()) collectionDao.upsertPersonAssetLinks(newLinks)
            if (rootPerson != null && rootPerson.sourceKind == PERSON_SOURCE_LOCAL_AI && latestAvatar != null) {
                collectionDao.updatePersonLocalAvatar(rootPid, latestAvatar)
            }
        }
        if (added > 0) {
            reconcilePersonAutoFaces(rootPid)
        }
        Result.success(added)
    }

    /**
     * Removes a face (Cloud seed, manual reference, or auto-selected reference) from the person's
     * reference bank without deleting the underlying photo from the album, then re-evaluates
     * auto-assigned photos for this person so polluted matches are cleaned up immediately.
     */
    suspend fun removeReferenceFace(
        personId: String,
        faceId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val face = aiDao.getFaceById(faceId)
            ?: return@withContext Result.failure(IllegalArgumentException("未找到参考图"))
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)

        database.withTransaction {
            aiDao.upsertDetectedFaces(
                listOf(face.copy(manualOverride = PhotoAiFlags.MANUAL_REF_EXCLUDED))
            )
        }
        reconcilePersonAutoFaces(rootPid)
        Result.success(Unit)
    }

    /**
     * Restores a previously removed iCloud `CPLFaceCrop` seed reference for [personId].
     */
    suspend fun restoreCloudSeedReference(personId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val seed = aiDao.getFaceById(seedFaceId(rootPid))
            ?: return@withContext Result.failure(IllegalArgumentException("未找到云端默认头像"))
        database.withTransaction {
            aiDao.upsertDetectedFaces(
                listOf(seed.copy(manualOverride = PhotoAiFlags.MANUAL_LOCKED))
            )
        }
        reconcilePersonAutoFaces(rootPid)
        Result.success(Unit)
    }

    /**
     * Sets a custom 512x512 HD cover avatar for [personId] cropped from the full original photo
     * [assetId] (centered on the person's face/pet box with 1.75x framing when available, or
     * centered square crop otherwise).
     */
    suspend fun setPersonCoverFromAsset(
        personId: String,
        assetId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val generator = generateCoverAvatarFromAsset
            ?: return@withContext Result.failure(IllegalStateException("封面裁剪器不可用"))
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val rootPerson = personById[rootPid]
        val matchingIds = allPersons.filter { resolveRootPersonId(it.id, personById) == rootPid }.map { it.id }
        val existingPersonFaces = if (matchingIds.isEmpty()) emptyList() else aiDao.getAllFacesForPersonsChunked(matchingIds)
        val expectedSubj = inferPersonSubjectKind(rootPerson, existingPersonFaces)

        val assetFaces = aiDao.getFacesForAsset(assetId).filter { it.manualOverride != PhotoAiFlags.MANUAL_DISMISSED }
        val preferredFace = assetFaces.firstOrNull {
            it.subjectKind == expectedSubj &&
                it.assignedPersonId != null &&
                resolveRootPersonId(it.assignedPersonId, personById) == rootPid
        } ?: assetFaces.firstOrNull {
            it.assignedPersonId != null && resolveRootPersonId(it.assignedPersonId, personById) == rootPid
        } ?: assetFaces.filter { it.subjectKind == expectedSubj }.maxByOrNull { it.qualityScore }

        val coverPath = generator.invoke(rootPid, assetId, preferredFace?.bboxJson)
            ?: return@withContext Result.failure(IllegalStateException("无法加载原图生成封面"))

        val oldPath = rootPerson?.localAvatarPath
        collectionDao.updatePersonLocalAvatar(rootPid, coverPath)
        if (!oldPath.isNullOrBlank() && oldPath != coverPath && File(oldPath).name.startsWith("cover_")) {
            runCatching { File(oldPath).delete() }
        }
        onDataChanged()
        Result.success(Unit)
    }

    /**
     * Restores [personId]'s cover avatar to its default (iCloud `faceCropUrl` for cloud people, or
     * the cleanest detected face avatar for local people).
     */
    suspend fun resetPersonCoverToDefault(personId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val rootPerson = personById[rootPid] ?: return@withContext Result.success(Unit)
        val oldPath = rootPerson.localAvatarPath

        val fallbackPath = if (rootPerson.sourceKind == PERSON_SOURCE_LOCAL_AI) {
            aiDao.getAllFacesForPerson(rootPid)
                .filter { it.assetId != SEED_ASSET_ID && !it.avatarPath.isNullOrBlank() }
                .sortedWith(
                    compareByDescending<PhotoDetectedFaceEntity> { it.manualOverride == PhotoAiFlags.MANUAL_REFERENCE }
                        .thenByDescending { it.qualityScore }
                )
                .firstOrNull()
                ?.avatarPath
        } else {
            null
        }

        collectionDao.updatePersonLocalAvatar(rootPid, fallbackPath)
        if (!oldPath.isNullOrBlank() && oldPath != fallbackPath && File(oldPath).name.startsWith("cover_")) {
            runCatching { File(oldPath).delete() }
        }
        onDataChanged()
        Result.success(Unit)
    }

    /**
     * Re-evaluates all auto-assigned (`MANUAL_AUTO`) faces currently under [personId] using its
     * updated reference bank, removing stale false positives and backfilling true matches from
     * unnamed local clusters.
     */
    suspend fun reconcilePersonAutoFaces(
        personId: String,
        config: ActiveVisionConfig = activeConfigProvider()
    ): Result<Unit> = withContext(Dispatchers.IO) {
        upgradePersonReferencesToOriginalIfNeeded(personId, config)
        clusterMutex.withLock {
            val allPersons = collectionDao.getAllPersons()
            val personById = allPersons.associateBy { it.id }
            val rootPid = resolveRootPersonId(personId, personById)
            val matchingIds = allPersons
                .filter { resolveRootPersonId(it.id, personById) == rootPid }
                .map { it.id }
                .distinct()

            val autoFacesToRecheck = aiDao.getAllFacesForPersonsChunked(matchingIds).filter {
                it.assetId != SEED_ASSET_ID && it.manualOverride == PhotoAiFlags.MANUAL_AUTO
            }
            val resetFaces = autoFacesToRecheck.map { it.copy(assignedPersonId = null) }

            if (resetFaces.isNotEmpty()) {
                database.withTransaction {
                    for (f in autoFacesToRecheck) {
                        for (pid in matchingIds) {
                            collectionDao.deletePersonAssetLink(pid, f.assetId)
                        }
                    }
                    aiDao.upsertDetectedFaces(resetFaces)
                }
                assignFacesLocked(resetFaces, config)
            }
            consolidateClustersLocked(config)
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
     * Moves specific assets to [targetPersonId] with `MANUAL_LOCKED` assignment protection
     * (does NOT forcibly turn low-quality/profile clips into reference prototypes — use
     * [addReferenceFace] / [addReferenceAssets] for explicit reference promotion).
     */
    suspend fun reassignAssetsToPerson(
        assetIds: List<String>,
        sourcePersonId: String?,
        targetPersonId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (assetIds.isEmpty()) return@withContext Result.success(Unit)
        val config = activeConfigProvider()
        database.withTransaction {
            val now = System.currentTimeMillis()
            if (!sourcePersonId.isNullOrBlank() && sourcePersonId != targetPersonId) {
                aiDao.upsertRejections(
                    assetIds.map { PhotoPersonRejectionEntity(sourcePersonId, it, now) }
                )
            }
            // Ensure a previously-named local target retains its core frontal references before
            // absorbing any manually moved clips.
            bootstrapReferencesForLocalPersonLocked(targetPersonId, config)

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
            consolidateClustersLocked(config)
        }
        onDataChanged()
        Result.success(Unit)
    }

    suspend fun mergePersonsLocally(sourcePersonId: String, targetPersonId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (sourcePersonId == targetPersonId) return@withContext Result.success(Unit)
            val config = activeConfigProvider()
            database.withTransaction {
                bootstrapReferencesForLocalPersonLocked(targetPersonId, config)
                aiDao.reassignAllFacesFromPerson(sourcePersonId, targetPersonId)
                collectionDao.migratePersonLinks(sourcePersonId, targetPersonId)
                collectionDao.deleteAllLinksForPerson(sourcePersonId)
                collectionDao.markPersonMerged(sourcePersonId, targetPersonId)
            }
            clusterMutex.withLock {
                consolidateClustersLocked(config)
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
                // Before resetting auto assignments, ensure named local persons without explicit
                // references keep their cleanest frontal anchors.
                val namedLocals = collectionDao.getAllPersons().filter {
                    it.sourceKind == PERSON_SOURCE_LOCAL_AI &&
                        it.verifiedType == 1 &&
                        it.mergeTargetId == null &&
                        (it.displayName.isNotBlank() || it.fullName.isNotBlank())
                }
                for (p in namedLocals) {
                    bootstrapReferencesForLocalPersonLocked(p.id, config)
                }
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

    /**
     * If a named local person (no cloud seed) has zero `MANUAL_REFERENCE` faces yet, promote up to
     * 3 cleanest, most central frontal faces from its existing cluster so it has rock-solid anchors.
     */
    private suspend fun bootstrapReferencesForLocalPersonLocked(
        personId: String,
        config: ActiveVisionConfig
    ) {
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val person = personById[rootPid] ?: return
        if (person.verifiedType != 1 || (person.displayName.isBlank() && person.fullName.isBlank())) return

        val faces = aiDao.getAllFacesForPerson(rootPid)
        if (faces.isEmpty()) return
        val hasPriorityAnchor = faces.any {
            (it.assetId == SEED_ASSET_ID && it.manualOverride == PhotoAiFlags.MANUAL_LOCKED) ||
                it.manualOverride == PhotoAiFlags.MANUAL_REFERENCE
        }
        if (hasPriorityAnchor) return

        val targetSubj = inferPersonSubjectKind(person, faces)
        val targetVer = if (targetSubj == PhotoAiFlags.SUBJECT_PET) config.petModelVer else config.humanModelVer
        val eligible = faces.filter {
            it.assetId != SEED_ASSET_ID &&
                it.subjectKind == targetSubj &&
                it.modelVersion == targetVer &&
                it.manualOverride != PhotoAiFlags.MANUAL_REF_EXCLUDED &&
                it.manualOverride != PhotoAiFlags.MANUAL_DISMISSED
        }
        if (eligible.isEmpty()) return

        // Prefer frontal high-quality faces; fall back to all eligible if none pass strict frontal check.
        val frontalPool = eligible.filter {
            ClusterMatchingEngine.isEligibleAutoReference(it.subjectKind, it.qualityScore, it.bboxJson)
        }
        val pool = if (frontalPool.isNotEmpty()) frontalPool else eligible
        val vecs = pool.map { CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(it.embeddingBlob)) }
        if (vecs.all { it.isEmpty() }) return

        // Critical legacy-upgrade safeguard: if this named local cluster already carries a
        // `localAvatarPath` pointing to its original cluster-creation face (the face the user
        // actually saw when naming it, e.g. before legacy drift polluted the cluster), anchor on
        // that original face instead of taking a medoid over potentially polluted auto faces.
        val originAvatarFace = person.localAvatarPath?.takeIf { it.isNotBlank() }?.let { avPath ->
            eligible.firstOrNull { it.avatarPath == avPath }
        }
        val originPair: Pair<PhotoDetectedFaceEntity, FloatArray> = if (originAvatarFace != null) {
            val ov = CompactVectorStore.l2Normalize(ClusterMatchingEngine.bytesToFloats(originAvatarFace.embeddingBlob))
            if (ov.isNotEmpty()) {
                originAvatarFace to ov
            } else {
                val medoidIdx = ClusterMatchingEngine.findMedoidIndex(vecs)
                pool[medoidIdx] to vecs[medoidIdx]
            }
        } else {
            val medoidIdx = ClusterMatchingEngine.findMedoidIndex(vecs)
            pool[medoidIdx] to vecs[medoidIdx]
        }

        val anchorVec = originPair.second
        val minCoherence = ClusterMatchingEngine.autoReferenceThreshold(targetSubj, targetVer)

        val ranked = pool.indices
            .map { idx ->
                val f = pool[idx]
                val sim = ClusterMatchingEngine.cosineNormalized(vecs[idx], anchorVec)
                Triple(f, vecs[idx], sim)
            }
            .filter { (_, _, sim) -> sim >= minCoherence || pool.size == 1 }
            .sortedByDescending { (f, _, sim) -> f.qualityScore * 0.45f + sim * 0.55f }

        val chosen = mutableListOf<Pair<PhotoDetectedFaceEntity, FloatArray>>()
        chosen += originPair
        for ((f, v, _) in ranked) {
            if (chosen.size >= 3) break
            if (chosen.any { it.first.faceId == f.faceId }) continue
            val maxDup = chosen.maxOf { ClusterMatchingEngine.cosineNormalized(v, it.second) }
            if (maxDup <= ClusterMatchingEngine.AUTO_REF_DUPLICATE_SIM_CAP) {
                chosen += f to v
            }
        }

        val promoted = chosen.map { (f, _) -> f.copy(manualOverride = PhotoAiFlags.MANUAL_REFERENCE) }
        aiDao.upsertDetectedFaces(promoted)
        val bestAvatar = promoted.firstOrNull { !it.avatarPath.isNullOrBlank() }?.avatarPath
        if (person.sourceKind == PERSON_SOURCE_LOCAL_AI && bestAvatar != null) {
            collectionDao.updatePersonLocalAvatar(rootPid, bestAvatar)
        }
    }

    private suspend fun buildPrototypeMap(
        personById: Map<String, PhotoPersonEntity>,
        includeUnnamedLocal: Boolean,
        config: ActiveVisionConfig,
        rootOf: (String) -> String
    ): MutableMap<String, ClusterPersonPrototype> {
        val bundles = buildPrototypeBundles(personById, includeUnnamedLocal, config, rootOf)
        val out = mutableMapOf<String, ClusterPersonPrototype>()
        for ((pid, b) in bundles) {
            out[pid] = b.prototype
        }
        return out
    }

    private suspend fun buildPrototypeBundles(
        personById: Map<String, PhotoPersonEntity>,
        includeUnnamedLocal: Boolean,
        config: ActiveVisionConfig,
        rootOf: (String) -> String
    ): Map<String, BuiltPrototypeBundle> {
        val map = mutableMapOf<String, BuiltPrototypeBundle>()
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
            val autoRefThresh = ClusterMatchingEngine.autoReferenceThreshold(subj, modelVer)
            val assigned = aiDao.getAssignedFacesBySubjectAndModelVer(subj, modelVer)
            val rejectedFacesAtVer = aiDao.getFacesWithAnyRejection(modelVer).filter { it.subjectKind == subj }
            val allFacesByAsset = aiDao.getFacesBySubjectAndModelVer(subj, modelVer).groupBy { it.assetId }

            data class VecFace(
                val face: PhotoDetectedFaceEntity,
                val vec: FloatArray
            )
            data class GroupAcc(
                val manualRefs: MutableList<VecFace> = mutableListOf(),
                val seeds: MutableList<VecFace> = mutableListOf(),
                val eligibleAuto: MutableList<VecFace> = mutableListOf(),
                val fallbackAuto: MutableList<VecFace> = mutableListOf()
            )
            val accByPerson = mutableMapOf<String, GroupAcc>()
            for (face in assigned) {
                if (face.manualOverride == PhotoAiFlags.MANUAL_REF_EXCLUDED) continue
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
                    face.assetId == SEED_ASSET_ID && face.manualOverride == PhotoAiFlags.MANUAL_LOCKED ->
                        acc.seeds += VecFace(face, vec)
                    face.manualOverride == PhotoAiFlags.MANUAL_REFERENCE ->
                        acc.manualRefs += VecFace(face, vec)
                    ClusterMatchingEngine.isEligibleAutoReference(subj, face.qualityScore, face.bboxJson) ->
                        acc.eligibleAuto += VecFace(face, vec)
                    face.qualityScore >= 0.40f ->
                        acc.fallbackAuto += VecFace(face, vec)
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
                // Priority references: explicit user MANUAL_REFERENCE first, then iCloud seed.
                val orderedPriorityEntries = (
                    acc.manualRefs.sortedByDescending { it.face.createdAt } +
                        acc.seeds
                    ).take(ClusterMatchingEngine.MAX_PRIORITY_PROTOTYPES)

                val keptPriorityVecs = orderedPriorityEntries.map { it.vec }
                val keptPriorityIds = orderedPriorityEntries.map { it.face.faceId }

                // Auto candidates: STRICT frontal + high-quality faces only (fallback only if a
                // person/cluster has ZERO priority anchors AND ZERO frontal faces).
                val autoPoolEntries = if (acc.eligibleAuto.isNotEmpty()) {
                    acc.eligibleAuto
                } else if (keptPriorityVecs.isEmpty()) {
                    acc.fallbackAuto
                } else {
                    emptyList()
                }

                val remainingBudget = minOf(
                    (ClusterMatchingEngine.MAX_PROTOTYPES_PER_PERSON - keptPriorityVecs.size).coerceAtLeast(0),
                    ClusterMatchingEngine.MAX_AUTO_PROTOTYPES
                )

                val chosenAutoEntries = mutableListOf<Pair<VecFace, Float>>()
                if (remainingBudget > 0 && autoPoolEntries.isNotEmpty()) {
                    val fixedAnchors: List<FloatArray>
                    val candidates: List<VecFace>
                    if (keptPriorityVecs.isNotEmpty()) {
                        fixedAnchors = keptPriorityVecs
                        candidates = autoPoolEntries
                    } else {
                        val medoidIdx = ClusterMatchingEngine.findMedoidIndex(autoPoolEntries.map { it.vec })
                        val medoid = autoPoolEntries[medoidIdx]
                        fixedAnchors = listOf(medoid.vec)
                        chosenAutoEntries += medoid to 1.0f
                        candidates = autoPoolEntries.filterIndexed { idx, _ -> idx != medoidIdx }
                    }

                    val ranked = candidates.mapNotNull { cand ->
                        val simToAnchor = fixedAnchors.maxOfOrNull {
                            ClusterMatchingEngine.cosineNormalized(cand.vec, it)
                        } ?: Float.NEGATIVE_INFINITY
                        // Unconfirmed auto faces must clear the strict anti-drift threshold against
                        // fixed anchors. User-confirmed faces (MANUAL_LOCKED via review banner ✓ or
                        // manual assignment) that pass the strict frontal/quality gate are allowed
                        // into "Auto" references with a lower anchor floor so cross-age/hairstyle/
                        // glasses frontal photos can still enrich the person's reference bank.
                        val isConfirmedEligible = cand.face.manualOverride == PhotoAiFlags.MANUAL_LOCKED &&
                            cand.face.assetId != SEED_ASSET_ID &&
                            ClusterMatchingEngine.isEligibleAutoReference(
                                subj,
                                cand.face.qualityScore,
                                cand.face.bboxJson
                            )
                        val minRequiredSim = if (isConfirmedEligible) {
                            MIN_CONFIRMED_AUTO_REF_SIM
                        } else {
                            autoRefThresh
                        }
                        if (simToAnchor < minRequiredSim) return@mapNotNull null
                        val confirmedBonus = if (isConfirmedEligible) 0.08f else 0f
                        val rankScore = cand.face.qualityScore * 0.40f + simToAnchor * 0.60f + confirmedBonus
                        Triple(cand, simToAnchor, rankScore)
                    }.sortedByDescending { it.third }

                    val selectedAll = (keptPriorityVecs + chosenAutoEntries.map { it.first.vec }).toMutableList()
                    for ((cand, simToAnchor, _) in ranked) {
                        if (chosenAutoEntries.size >= remainingBudget) break
                        val maxDup = selectedAll.maxOfOrNull {
                            ClusterMatchingEngine.cosineNormalized(cand.vec, it)
                        } ?: Float.NEGATIVE_INFINITY
                        if (maxDup > ClusterMatchingEngine.AUTO_REF_DUPLICATE_SIM_CAP) continue
                        chosenAutoEntries += cand to simToAnchor
                        selectedAll += cand.vec
                    }
                }

                val diverseAutoVecs = chosenAutoEntries.map { it.first.vec }
                val negs = negsByPerson[pid].orEmpty()
                val centroid = ClusterMatchingEngine.computeAdaptiveCentroid(keptPriorityVecs, diverseAutoVecs, negs)
                val proto = ClusterPersonPrototype(
                    personId = pid,
                    subjectKind = subj,
                    vectors = diverseAutoVecs.toMutableList(),
                    priorityVectors = keptPriorityVecs.toMutableList(),
                    negativeVectors = negs.toMutableList(),
                    adaptiveCentroid = centroid
                )
                map[pid] = BuiltPrototypeBundle(
                    prototype = proto,
                    priorityFaceIds = keptPriorityIds,
                    autoFaceIds = chosenAutoEntries.map { it.first.face.faceId },
                    autoAnchorSims = chosenAutoEntries.associate { it.first.face.faceId to it.second }
                )
            }
        }
        return map
    }

    /**
     * Upgrades any thumbnail-cropped active reference faces (manual or auto-selected) of [personId]
     * to full-original crops + embeddings so reference banks are strictly original-resolution.
     * Returns `true` if at least one reference face was upgraded.
     */
    suspend fun upgradePersonReferencesToOriginalIfNeeded(
        personId: String,
        config: ActiveVisionConfig = activeConfigProvider()
    ): Boolean = withContext(Dispatchers.IO) {
        val refiner = refineAssetFacesWithOriginal ?: return@withContext false
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val rootPid = resolveRootPersonId(personId, personById)
        val rootPerson = personById[rootPid] ?: return@withContext false
        val isNamed = rootPerson.verifiedType == 1 &&
            (rootPerson.displayName.isNotBlank() || rootPerson.fullName.isNotBlank())
        val bundles = buildPrototypeBundles(
            personById = personById,
            includeUnnamedLocal = !isNamed,
            config = config,
            rootOf = { resolveRootPersonId(it, personById) }
        )
        val bundle = bundles[rootPid] ?: return@withContext false
        val activeRefIds = (bundle.priorityFaceIds + bundle.autoFaceIds).toSet()
        if (activeRefIds.isEmpty()) return@withContext false

        val matchingIds = allPersons.filter { resolveRootPersonId(it.id, personById) == rootPid }.map { it.id }
        val facesToUpgrade = aiDao.getAllFacesForPersonsChunked(matchingIds).filter {
            it.faceId in activeRefIds &&
                it.assetId != SEED_ASSET_ID &&
                !ClusterMatchingEngine.isOriginalCrop(it.bboxJson)
        }
        if (facesToUpgrade.isEmpty()) return@withContext false

        val upgraded = mutableListOf<PhotoDetectedFaceEntity>()
        for ((assetId, assetFaces) in facesToUpgrade.groupBy { it.assetId }) {
            currentCoroutineContext().ensureActive()
            val map = runCatching { refiner.invoke(assetId, assetFaces, config) }.getOrDefault(emptyMap())
            upgraded += map.values
        }
        if (upgraded.isNotEmpty()) {
            aiDao.upsertDetectedFaces(upgraded)
            return@withContext true
        }
        false
    }

    /**
     * Silently upgrades all thumbnail-cropped active reference faces across EVERY named person
     * in the background (invoked by the background AI indexing worker), so users never wait
     * when opening the References sheet.
     */
    suspend fun upgradeAllNamedReferencesToOriginalIfNeeded(
        config: ActiveVisionConfig = activeConfigProvider(),
        shouldPause: () -> Boolean = { false }
    ): Int = withContext(Dispatchers.IO) {
        val refiner = refineAssetFacesWithOriginal ?: return@withContext 0
        val allPersons = collectionDao.getAllPersons()
        val personById = allPersons.associateBy { it.id }
        val bundles = buildPrototypeBundles(
            personById = personById,
            includeUnnamedLocal = false,
            config = config,
            rootOf = { resolveRootPersonId(it, personById) }
        )
        val allActiveRefIds = bundles.values
            .flatMap { it.priorityFaceIds + it.autoFaceIds }
            .toSet()
        if (allActiveRefIds.isEmpty()) return@withContext 0

        val candidateFaces = (
            aiDao.getAssignedFacesBySubjectAndModelVer(PhotoAiFlags.SUBJECT_HUMAN, config.humanModelVer) +
                aiDao.getAssignedFacesBySubjectAndModelVer(PhotoAiFlags.SUBJECT_PET, config.petModelVer)
            ).filter {
                it.faceId in allActiveRefIds &&
                    it.assetId != SEED_ASSET_ID &&
                    !ClusterMatchingEngine.isOriginalCrop(it.bboxJson)
            }
        if (candidateFaces.isEmpty()) return@withContext 0

        var upgradedCount = 0
        val pendingBatch = mutableListOf<PhotoDetectedFaceEntity>()
        for ((assetId, assetFaces) in candidateFaces.groupBy { it.assetId }) {
            currentCoroutineContext().ensureActive()
            if (shouldPause()) break
            val map = runCatching { refiner.invoke(assetId, assetFaces, config) }.getOrDefault(emptyMap())
            if (map.isNotEmpty()) {
                pendingBatch += map.values
                upgradedCount += map.size
                if (pendingBatch.size >= 4) {
                    aiDao.upsertDetectedFaces(pendingBatch)
                    pendingBatch.clear()
                }
            }
        }
        if (pendingBatch.isNotEmpty()) {
            aiDao.upsertDetectedFaces(pendingBatch)
            pendingBatch.clear()
        }
        if (upgradedCount > 0) {
            Log.i(TAG, "Silently upgraded $upgradedCount named-person references to full-original crops")
            rescanLocalClustersIncremental(config)
        }
        upgradedCount
    }

    private fun inferPersonSubjectKind(
        person: PhotoPersonEntity?,
        existingFaces: List<PhotoDetectedFaceEntity>
    ): Int {
        val detType = person?.detectionType ?: 0
        if (detType >= 2) return PhotoAiFlags.SUBJECT_PET
        if (detType == 1) return PhotoAiFlags.SUBJECT_HUMAN
        // iCloud frequently reports detectionType == 0 for both people and pets; check the
        // extracted seed anchor first, then majority of existing detected entries.
        existingFaces.firstOrNull { it.assetId == SEED_ASSET_ID }?.let { return it.subjectKind }
        if (existingFaces.isNotEmpty()) {
            val petCount = existingFaces.count { it.subjectKind == PhotoAiFlags.SUBJECT_PET }
            val humanCount = existingFaces.size - petCount
            if (petCount > humanCount) return PhotoAiFlags.SUBJECT_PET
        }
        return PhotoAiFlags.SUBJECT_HUMAN
    }

    private fun resolveRootPersonId(
        id: String,
        personById: Map<String, PhotoPersonEntity>
    ): String {
        var cur = id
        val visited = mutableSetOf(cur)
        while (true) {
            val next = personById[cur]?.mergeTargetId?.takeIf { it.isNotBlank() } ?: break
            if (!visited.add(next)) break
            cur = next
        }
        return cur
    }

    internal fun downloadCropBitmap(urlStr: String): Bitmap? = try {
        val conn = AppleUrlPolicy.openValidatedConnection(
            initialUrl = urlStr,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 10_000,
            userAgent = "AClouDroid"
        )
        try {
            if (conn.responseCode !in 200..299) return null
            val declaredLen = conn.contentLengthLong
            if (declaredLen > MAX_CROP_BYTES) {
                Log.w(TAG, "Refusing oversized face crop length=$declaredLen")
                return null
            }
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            conn.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_CROP_BYTES) {
                        Log.w(TAG, "Aborted oversized face crop stream after $total bytes")
                        return null
                    }
                    baos.write(buf, 0, n)
                }
            }
            BoundedBitmapDecoder.decodeSampledBitmap(baos.toByteArray(), MAX_CROP_DECODE_SIDE)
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
        private const val MAX_ORIGINAL_REFINEMENTS_PER_PASS = 40
        private const val MIN_CONFIRMED_AUTO_REF_SIM = 0.25f
        private const val MAX_CROP_BYTES = 16L * 1024L * 1024L
        private const val MAX_CROP_DECODE_SIDE = 1024
        private fun seedFaceId(personId: String): String = "__SEED_$personId"
    }
}
