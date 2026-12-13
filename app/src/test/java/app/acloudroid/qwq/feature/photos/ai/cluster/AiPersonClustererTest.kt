package app.acloudroid.qwq.feature.photos.ai.cluster

import app.acloudroid.qwq.data.settings.AiVisionTier
import app.acloudroid.qwq.feature.photos.ai.model.AiModelCatalog
import app.acloudroid.qwq.feature.photos.ai.model.AiModelPackId
import app.acloudroid.qwq.feature.photos.ai.store.CompactVectorStore
import app.acloudroid.qwq.feature.photos.data.db.PhotoAiFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class AiPersonClustererTest {

    @Test
    fun `findBestMatchingPerson matches closest prototype and skips rejected personIds`() {
        val vAlice = CompactVectorStore.l2Normalize(FloatArray(512) { if (it < 32) 1f else 0f })
        val vBob = CompactVectorStore.l2Normalize(FloatArray(512) { if (it in 32 until 64) 1f else 0f })
        val vQuery = CompactVectorStore.l2Normalize(FloatArray(512) { if (it < 28) 1f else 0f })

        val prototypes = mapOf(
            "alice" to ClusterPersonPrototype("alice", PhotoAiFlags.SUBJECT_HUMAN, mutableListOf(vAlice)),
            "bob" to ClusterPersonPrototype("bob", PhotoAiFlags.SUBJECT_HUMAN, mutableListOf(vBob))
        )

        val matched = ClusterMatchingEngine.findBestMatchingPerson(
            embedding = vQuery,
            subjectKind = PhotoAiFlags.SUBJECT_HUMAN,
            blockedPersonIds = emptySet(),
            prototypes = prototypes
        )
        assertEquals("alice", matched)

        // Rejecting "alice" ("不是 alice") guarantees hard exclusion forever
        val afterReject = ClusterMatchingEngine.findBestMatchingPerson(
            embedding = vQuery,
            subjectKind = PhotoAiFlags.SUBJECT_HUMAN,
            blockedPersonIds = setOf("alice"),
            prototypes = prototypes
        )
        assertNull(afterReject)
    }

    @Test
    fun `pet matching ignores human prototypes and respects higher pet threshold`() {
        val vCat = CompactVectorStore.l2Normalize(FloatArray(768) { if (it < 50) 1f else 0f })
        val prototypes = mapOf(
            "potato" to ClusterPersonPrototype("potato", PhotoAiFlags.SUBJECT_PET, mutableListOf(vCat))
        )

        val humanCheck = ClusterMatchingEngine.findBestMatchingPerson(
            embedding = vCat,
            subjectKind = PhotoAiFlags.SUBJECT_HUMAN,
            blockedPersonIds = emptySet(),
            prototypes = prototypes
        )
        assertNull(humanCheck)

        val petCheck = ClusterMatchingEngine.findBestMatchingPerson(
            embedding = vCat,
            subjectKind = PhotoAiFlags.SUBJECT_PET,
            blockedPersonIds = emptySet(),
            prototypes = prototypes
        )
        assertEquals("potato", petCheck)
    }

    @Test
    fun `selectDiversePrototypes retains more than 5 vectors and picks diverse poses while excluding outliers`() {
        val priority = (0 until 6).map { k ->
            CompactVectorStore.l2Normalize(FloatArray(64) { i ->
                when (i) {
                    0 -> 1f
                    k + 1 -> 0.25f
                    else -> 0f
                }
            })
        }
        val redundant = CompactVectorStore.l2Normalize(FloatArray(64) { i ->
            when (i) {
                0 -> 1f
                1 -> 0.24f
                else -> 0f
            }
        })
        val novelPose = CompactVectorStore.l2Normalize(FloatArray(64) { i ->
            when (i) {
                0 -> 0.72f
                20 -> 0.69f
                else -> 0f
            }
        })
        val unrelatedOutlier = CompactVectorStore.l2Normalize(FloatArray(64) { i -> if (i == 63) 1f else 0f })

        val autoPool = List(16) { redundant } + listOf(novelPose, unrelatedOutlier)
        val (keptPriority, chosenAuto) = ClusterMatchingEngine.selectDiversePrototypes(
            priorityVectors = priority,
            autoVectors = autoPool,
            minCoherence = 0.45f
        )

        assertEquals(6, keptPriority.size)
        assertEquals(ClusterMatchingEngine.MAX_PROTOTYPES_PER_PERSON, keptPriority.size + chosenAuto.size)
        assertTrue(chosenAuto.isNotEmpty())
        // First auto pick under farthest-point coherent selection should be the diverse pose rather than duplicate
        assertTrue(ClusterMatchingEngine.cosineNormalized(chosenAuto.first(), novelPose) > 0.99f)
        // Outlier should never be selected
        assertTrue(chosenAuto.none { ClusterMatchingEngine.cosineNormalized(it, unrelatedOutlier) > 0.9f })
    }

    @Test
    fun `adaptive centroid and hard-negative repulsion suppress false-positive Not-xxx matches`() {
        val vPos = CompactVectorStore.l2Normalize(FloatArray(64) { i -> if (i < 8) 1f else 0f })
        // Confusable false positive sharing dimensions 0..3 with pos and 8..19 outside (cos ~ 0.40)
        val vNeg = CompactVectorStore.l2Normalize(FloatArray(64) { i -> if (i < 4 || i in 8 until 20) 1f else 0f })

        val plainPosMean = vPos
        val shiftedCentroid = ClusterMatchingEngine.computeAdaptiveCentroid(
            priorityVectors = listOf(vPos),
            autoVectors = emptyList(),
            negativeVectors = listOf(vNeg)
        )!!

        val negSimPlain = ClusterMatchingEngine.cosineNormalized(vNeg, plainPosMean)
        val negSimShifted = ClusterMatchingEngine.cosineNormalized(vNeg, shiftedCentroid)
        assertTrue("Expected shifted centroid ($negSimShifted) to repel negative sample ($negSimPlain)", negSimShifted < negSimPlain)

        val proto = ClusterPersonPrototype(
            personId = "mo",
            subjectKind = PhotoAiFlags.SUBJECT_HUMAN,
            vectors = mutableListOf(),
            priorityVectors = mutableListOf(vPos),
            negativeVectors = mutableListOf(vNeg),
            adaptiveCentroid = shiftedCentroid
        )
        val map = mapOf("mo" to proto)

        // True positive still matches cleanly
        assertEquals(
            "mo",
            ClusterMatchingEngine.findBestMatchingPerson(vPos, PhotoAiFlags.SUBJECT_HUMAN, emptySet(), map, modelVersion = 2)
        )
        // Borderline sample near rejected negative is suppressed even without asset-level block entry
        val vNearNeg = CompactVectorStore.l2Normalize(FloatArray(64) { i ->
            when {
                i < 4 -> 1.1f
                i in 8 until 19 -> 0.95f
                else -> 0f
            }
        })
        assertNull(
            ClusterMatchingEngine.findBestMatchingPerson(vNearNeg, PhotoAiFlags.SUBJECT_HUMAN, emptySet(), map, modelVersion = 2)
        )
    }

    @Test
    fun `matchThreshold and tier catalog calibrate across Lightweight Balanced Flagship and DINOv2`() {
        val tMbf = ClusterMatchingEngine.matchThreshold(PhotoAiFlags.SUBJECT_HUMAN, 1)
        val tR50 = ClusterMatchingEngine.matchThreshold(PhotoAiFlags.SUBJECT_HUMAN, 2)
        val tGlint = ClusterMatchingEngine.matchThreshold(PhotoAiFlags.SUBJECT_HUMAN, 3)
        assertTrue(tMbf > tR50 && tR50 > tGlint)

        val tSiglip = ClusterMatchingEngine.matchThreshold(PhotoAiFlags.SUBJECT_PET, PhotoAiFlags.PET_MODEL_VER_SIGLIP2)
        val tDino = ClusterMatchingEngine.matchThreshold(PhotoAiFlags.SUBJECT_PET, PhotoAiFlags.PET_MODEL_VER_DINOV2)
        assertTrue(tSiglip > tDino)

        assertEquals(AiModelPackId.VISION_FACE_PET, AiModelCatalog.visionPackForTier(AiVisionTier.LIGHTWEIGHT))
        assertEquals(AiModelPackId.VISION_BALANCED, AiModelCatalog.visionPackForTier(AiVisionTier.BALANCED))
        assertEquals(AiModelPackId.VISION_FLAGSHIP_FACE, AiModelCatalog.visionPackForTier(AiVisionTier.FLAGSHIP))

        // Verify cosine 0.385 passes GlintR100 (ver 3, 0.37) while staying below MBF (ver 1, 0.41)
        val protoHuman = CompactVectorStore.l2Normalize(FloatArray(512) { i -> if (i == 0) 1f else 0f })
        val alphaH = 0.385f
        val queryHuman = CompactVectorStore.l2Normalize(FloatArray(512) { i ->
            when (i) {
                0 -> alphaH
                1 -> sqrt(1f - alphaH * alphaH)
                else -> 0f
            }
        })
        val humanMap = mapOf("p" to ClusterPersonPrototype("p", PhotoAiFlags.SUBJECT_HUMAN, mutableListOf(protoHuman)))
        assertNull(ClusterMatchingEngine.findBestMatchingPerson(queryHuman, PhotoAiFlags.SUBJECT_HUMAN, emptySet(), humanMap, modelVersion = 1))
        assertEquals("p", ClusterMatchingEngine.findBestMatchingPerson(queryHuman, PhotoAiFlags.SUBJECT_HUMAN, emptySet(), humanMap, modelVersion = 3))

        // Verify cosine 0.65 passes DINOv2 (0.60) while staying below SigLIP 2 (0.72)
        val protoPet = CompactVectorStore.l2Normalize(FloatArray(768) { i -> if (i == 0) 1f else 0f })
        val alphaP = 0.65f
        val queryPet = CompactVectorStore.l2Normalize(FloatArray(768) { i ->
            when (i) {
                0 -> alphaP
                1 -> sqrt(1f - alphaP * alphaP)
                else -> 0f
            }
        })
        val petMap = mapOf("cat" to ClusterPersonPrototype("cat", PhotoAiFlags.SUBJECT_PET, mutableListOf(protoPet)))
        assertNull(
            ClusterMatchingEngine.findBestMatchingPerson(
                queryPet,
                PhotoAiFlags.SUBJECT_PET,
                emptySet(),
                petMap,
                modelVersion = PhotoAiFlags.PET_MODEL_VER_SIGLIP2
            )
        )
        assertEquals(
            "cat",
            ClusterMatchingEngine.findBestMatchingPerson(
                queryPet,
                PhotoAiFlags.SUBJECT_PET,
                emptySet(),
                petMap,
                modelVersion = PhotoAiFlags.PET_MODEL_VER_DINOV2
            )
        )
    }

    @Test
    fun `isSeedCropPet disambiguates close-up pet crops despite false-positive face detection`() {
        // Explicit CloudKit detectionType always wins
        assertTrue(ClusterMatchingEngine.isSeedCropPet(detectionType = 2, petScore = 0f, humanScore = 0.9f))
        assertFalse(ClusterMatchingEngine.isSeedCropPet(detectionType = 1, petScore = 0.9f, humanScore = 0.2f))

        // Unknown detectionType (0): cat crop triggering det_10g ~0.58 while YOLOv10m scores 0.90 is classified as pet
        assertTrue(ClusterMatchingEngine.isSeedCropPet(detectionType = 0, petScore = 0.90f, humanScore = 0.58f))
        // Genuine human crop with strong det_10g and no pet score
        assertFalse(ClusterMatchingEngine.isSeedCropPet(detectionType = 0, petScore = 0f, humanScore = 0.89f))
    }

    @Test
    fun `float byte serialization roundtrips accurately`() {
        val src = FloatArray(16) { idx -> (idx - 7) * 0.25f }
        val bytes = ClusterMatchingEngine.floatsToBytes(src)
        val restored = ClusterMatchingEngine.bytesToFloats(bytes)
        assertEquals(src.size, restored.size)
        for (i in src.indices) {
            assertTrue(kotlin.math.abs(src[i] - restored[i]) < 1e-6f)
        }
    }
}
