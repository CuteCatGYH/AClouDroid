package app.acloudroid.qwq.feature.photos.ai.engine

import ai.onnxruntime.OnnxTensor
import android.graphics.Bitmap
import android.graphics.Canvas
import app.acloudroid.qwq.data.settings.AiVisionTier
import app.acloudroid.qwq.feature.photos.ai.model.AiModelCatalog
import app.acloudroid.qwq.feature.photos.ai.model.AiModelFileSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DetectedPetResult(
    val classId: Int,
    val x1Norm: Float,
    val y1Norm: Float,
    val x2Norm: Float,
    val y2Norm: Float,
    val score: Float,
    val embedding: FloatArray,
    val cropAvatar: Bitmap
)

/**
 * End-to-end pet detector (`YOLOv10n INT8`, COCO classes cat=15 / dog=16 / bird=14) paired with
 * [SigLip2Engine] crop embedding for pet appearance matching and clustering.
 */
class PetPipelineEngine(
    private val sessionPool: AiSessionPool,
    private val sigLip2Engine: SigLip2Engine? = null,
    private val dinoV2Engine: DinoV2Engine? = null
) {
    /**
     * Checks whether a `CPLFaceCrop` avatar contains a cat, dog, or bird using `YOLOv10`.
     */
    suspend fun containsPet(
        sourceBitmap: Bitmap,
        tier: AiVisionTier = AiVisionTier.LIGHTWEIGHT
    ): Boolean = bestPetScore(sourceBitmap, tier) > 0f

    /**
     * Returns highest COCO cat/dog/bird confidence on a `CPLFaceCrop` avatar (`0f` if none).
     */
    suspend fun bestPetScore(
        sourceBitmap: Bitmap,
        tier: AiVisionTier = AiVisionTier.LIGHTWEIGHT
    ): Float = withContext(Dispatchers.Default) {
        val w = sourceBitmap.width.coerceAtLeast(1)
        val h = sourceBitmap.height.coerceAtLeast(1)
        val padded = if (maxOf(w, h) < 420) {
            val side = (maxOf(w, h) * 2).coerceAtLeast(320)
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { bmp ->
                val c = Canvas(bmp)
                c.drawColor(0xFF1E1E1E.toInt())
                c.drawBitmap(sourceBitmap, (side - w) / 2f, (side - h) / 2f, null)
            }
        } else {
            sourceBitmap
        }
        try {
            detectRawPets(padded, detSpecForTier(tier), SEED_PET_SCORE_THRESHOLD).maxOfOrNull { it[4] } ?: 0f
        } finally {
            if (padded !== sourceBitmap) padded.recycle()
        }
    }

    suspend fun detectAndEmbedPets(
        sourceBitmap: Bitmap,
        tier: AiVisionTier = AiVisionTier.LIGHTWEIGHT,
        useDinoV2: Boolean = false
    ): List<DetectedPetResult> =
        withContext(Dispatchers.Default) {
            val srcW = sourceBitmap.width.coerceAtLeast(1)
            val srcH = sourceBitmap.height.coerceAtLeast(1)
            val threshold = if (tier == AiVisionTier.LIGHTWEIGHT) PET_SCORE_THRESHOLD_LITE else PET_SCORE_THRESHOLD_STRONG
            val (rawDetections, scale) = detectRawPetsWithScale(sourceBitmap, detSpecForTier(tier), threshold)

            if (rawDetections.isEmpty()) return@withContext emptyList()
            val results = mutableListOf<DetectedPetResult>()
            val coordScale = if (rawDetections.maxOf { maxOf(it[2], it[3]) } <= 2.0f) {
                YOLO_INPUT_SIZE.toFloat()
            } else {
                1f
            }
            val minArea = srcW * srcH * MIN_PET_AREA_RATIO

            for (det in rawDetections.sortedByDescending { it[4] }.take(MAX_PETS_PER_IMAGE)) {
                val x1 = (det[0] * coordScale) / scale
                val y1 = (det[1] * coordScale) / scale
                val x2 = (det[2] * coordScale) / scale
                val y2 = (det[3] * coordScale) / scale
                val bw = (x2 - x1).coerceAtLeast(1f)
                val bh = (y2 - y1).coerceAtLeast(1f)
                if (bw < 28f || bh < 28f || (bw * bh) < minArea) continue

                val padX = bw * 0.10f
                val padY = bh * 0.10f
                val cx1 = (x1 - padX).toInt().coerceIn(0, srcW - 1)
                val cy1 = (y1 - padY).toInt().coerceIn(0, srcH - 1)
                val cx2 = (x2 + padX).toInt().coerceIn(cx1 + 1, srcW)
                val cy2 = (y2 + padY).toInt().coerceIn(cy1 + 1, srcH)

                val cropRaw = Bitmap.createBitmap(sourceBitmap, cx1, cy1, cx2 - cx1, cy2 - cy1)
                val avatarScaled = Bitmap.createScaledBitmap(cropRaw, PET_AVATAR_SIZE, PET_AVATAR_SIZE, true)
                val avatar = if (avatarScaled === sourceBitmap) {
                    avatarScaled.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    avatarScaled
                }
                val emb = when {
                    useDinoV2 && dinoV2Engine != null -> dinoV2Engine.encodeImage(cropRaw)
                    sigLip2Engine != null -> sigLip2Engine.encodeImage(cropRaw)
                    else -> FloatArray(0)
                }
                if (cropRaw !== sourceBitmap && cropRaw !== avatar) cropRaw.recycle()
                if (emb.isEmpty()) {
                    if (avatar !== sourceBitmap) avatar.recycle()
                    continue
                }

                results += DetectedPetResult(
                    classId = det[5].toInt(),
                    x1Norm = (cx1.toFloat() / srcW).coerceIn(0f, 1f),
                    y1Norm = (cy1.toFloat() / srcH).coerceIn(0f, 1f),
                    x2Norm = (cx2.toFloat() / srcW).coerceIn(0f, 1f),
                    y2Norm = (cy2.toFloat() / srcH).coerceIn(0f, 1f),
                    score = det[4],
                    embedding = emb,
                    cropAvatar = avatar
                )
            }
            results
        }

    private suspend fun detectRawPets(
        sourceBitmap: Bitmap,
        detSpec: AiModelFileSpec,
        scoreThreshold: Float
    ): List<FloatArray> = detectRawPetsWithScale(sourceBitmap, detSpec, scoreThreshold).first

    private suspend fun detectRawPetsWithScale(
        sourceBitmap: Bitmap,
        detSpec: AiModelFileSpec,
        scoreThreshold: Float
    ): Pair<List<FloatArray>, Float> {
        val env = sessionPool.env()
        val lb = BitmapAiUtils.letterboxTopLeft(sourceBitmap, YOLO_INPUT_SIZE)

        val rawDetections = mutableListOf<FloatArray>()
        try {
            val pixels = IntArray(YOLO_INPUT_SIZE * YOLO_INPUT_SIZE)
            lb.bitmap.getPixels(pixels, 0, YOLO_INPUT_SIZE, 0, 0, YOLO_INPUT_SIZE, YOLO_INPUT_SIZE)
            val plane = YOLO_INPUT_SIZE * YOLO_INPUT_SIZE
            val fb = ByteBuffer.allocateDirect(3 * plane * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val inv255 = 1f / 255f
            for (c in 0..2) {
                val shift = when (c) {
                    0 -> 16
                    1 -> 8
                    else -> 0
                }
                for (i in 0 until plane) {
                    fb.put(((pixels[i] shr shift) and 0xFF) * inv255)
                }
            }
            fb.rewind()

            sessionPool.withSession(detSpec) { detSession ->
                val inName = detSession.inputNames.first()
                OnnxTensor.createTensor(
                    env,
                    fb,
                    longArrayOf(1L, 3L, YOLO_INPUT_SIZE.toLong(), YOLO_INPUT_SIZE.toLong())
                ).use { tensor ->
                    detSession.run(mapOf(inName to tensor)).use { res ->
                        val outBuf = (res[0] as OnnxTensor).floatBuffer
                        val flat = FloatArray(outBuf.remaining())
                        outBuf.get(flat)
                        val rows = flat.size / 6
                        for (r in 0 until rows) {
                            val off = r * 6
                            val conf = flat[off + 4]
                            val cls = flat[off + 5].toInt()
                            if (conf >= scoreThreshold && cls in PET_CLASS_IDS) {
                                rawDetections += floatArrayOf(
                                    flat[off], flat[off + 1], flat[off + 2], flat[off + 3], conf, cls.toFloat()
                                )
                            }
                        }
                    }
                }
            }
        } finally {
            lb.bitmap.recycle()
        }
        return rawDetections to lb.scale
    }

    private fun detSpecForTier(tier: AiVisionTier): AiModelFileSpec = when (tier) {
        AiVisionTier.LIGHTWEIGHT -> AiModelCatalog.PET_YOLO_DET
        AiVisionTier.BALANCED, AiVisionTier.FLAGSHIP -> AiModelCatalog.PET_YOLO_M_DET
    }

    companion object {
        const val YOLO_INPUT_SIZE = 640
        private const val PET_AVATAR_SIZE = 160
        private const val PET_SCORE_THRESHOLD_LITE = 0.50f
        private const val PET_SCORE_THRESHOLD_STRONG = 0.52f
        private const val SEED_PET_SCORE_THRESHOLD = 0.30f
        private const val MIN_PET_AREA_RATIO = 0.008f
        private const val MAX_PETS_PER_IMAGE = 6
        private val PET_CLASS_IDS = setOf(14, 15, 16) // COCO: bird, cat, dog
    }
}
