package app.acloudroid.qwq.feature.photos.ai.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import app.acloudroid.qwq.data.settings.AiVisionTier
import app.acloudroid.qwq.feature.photos.ai.model.AiModelCatalog
import app.acloudroid.qwq.feature.photos.ai.model.AiModelFileSpec
import app.acloudroid.qwq.feature.photos.ai.store.CompactVectorStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class DetectedHumanFaceResult(
    val x1Norm: Float,
    val y1Norm: Float,
    val x2Norm: Float,
    val y2Norm: Float,
    val detScore: Float,
    val qualityScore: Float,
    val frontalScore: Float = 0f,
    val embedding: FloatArray,
    val alignedAvatar: Bitmap
)

/**
 * InsightFace `buffalo_sc` pipeline (`SCRFD-500MF` detection + 5-point Umeyama affine crop +
 * `MobileFaceNet w600k_mbf` 512-dim L2 embedding).
 */
class FacePipelineEngine(
    private val sessionPool: AiSessionPool
) {
    private data class FaceCandidate(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val score: Float,
        val kps: FloatArray
    )

    suspend fun detectAndEmbedFaces(
        sourceBitmap: Bitmap,
        tier: AiVisionTier = AiVisionTier.LIGHTWEIGHT
    ): List<DetectedHumanFaceResult> =
        withContext(Dispatchers.Default) {
            val srcW = sourceBitmap.width.coerceAtLeast(1)
            val srcH = sourceBitmap.height.coerceAtLeast(1)
            val candidates = detectFacesRaw(sourceBitmap, detSpecForTier(tier))
            if (candidates.isEmpty()) return@withContext emptyList()

            sessionPool.withSession(recSpecForTier(tier)) { recSession ->
                val results = mutableListOf<DetectedHumanFaceResult>()

                for (cand in candidates.take(MAX_FACES_PER_IMAGE)) {
                    val aligned = warpAlignedFace(sourceBitmap, cand.kps)
                    val sharpness = BitmapAiUtils.laplacianVariance(aligned)
                    val boxW = (cand.x2 - cand.x1).coerceAtLeast(1f)
                    val boxH = (cand.y2 - cand.y1).coerceAtLeast(1f)
                    if (sharpness < MIN_LAPLACIAN_SHARPNESS) {
                        aligned.recycle()
                        continue
                    }
                    val emb = runFaceEmbedding(recSession, aligned)
                    val frontal = computeFrontalScore(
                        kps = cand.kps,
                        boxW = boxW,
                        boxH = boxH
                    )
                    val quality = (cand.score * 0.6f + (sharpness / 120f).coerceIn(0f, 1f) * 0.4f)
                    results += DetectedHumanFaceResult(
                        x1Norm = (cand.x1 / srcW).coerceIn(0f, 1f),
                        y1Norm = (cand.y1 / srcH).coerceIn(0f, 1f),
                        x2Norm = (cand.x2 / srcW).coerceIn(0f, 1f),
                        y2Norm = (cand.y2 / srcH).coerceIn(0f, 1f),
                        detScore = cand.score,
                        qualityScore = quality,
                        frontalScore = frontal,
                        embedding = emb,
                        alignedAvatar = aligned
                    )
                }
                results
            }
        }

    /**
     * Quick SCRFD face-presence check (on a 2x-padded canvas so tight square `CPLFaceCrop`
     * headshots stay inside SCRFD's receptive field).
     */
    suspend fun hasHumanFace(
        cropBitmap: Bitmap,
        tier: AiVisionTier = AiVisionTier.LIGHTWEIGHT
    ): Boolean = bestHumanFaceScore(cropBitmap, tier) > 0f

    /**
     * Returns highest SCRFD face confidence on a padded tight headshot crop (`0f` if none).
     */
    suspend fun bestHumanFaceScore(
        cropBitmap: Bitmap,
        tier: AiVisionTier = AiVisionTier.LIGHTWEIGHT
    ): Float = withContext(Dispatchers.Default) {
        detectSeedFacesRaw(cropBitmap, detSpecForTier(tier)).firstOrNull()?.score ?: 0f
    }

    /**
     * Extracts a 512-d human face embedding from an iCloud `CPLFaceCrop` avatar bitmap.
     * Pads tight crops 2x so SCRFD reliably locates 5-point landmarks; falls back cleanly to
     * centered 112x112 scaling if detection still misses.
     */
    suspend fun embedSeedFaceCrop(
        cropBitmap: Bitmap,
        tier: AiVisionTier = AiVisionTier.LIGHTWEIGHT
    ): FloatArray = withContext(Dispatchers.Default) {
        val detSpec = detSpecForTier(tier)
        val recSpec = recSpecForTier(tier)
        val (padded, offsetX, offsetY) = padCropForDetection(cropBitmap)
        return@withContext try {
            val detected = detectFacesRaw(padded, detSpec, scoreThreshold = SEED_SCORE_THRESHOLD)
            val aligned = if (detected.isNotEmpty()) {
                val origKps = detected.first().kps.copyOf()
                for (p in 0 until 5) {
                    origKps[p * 2] -= offsetX
                    origKps[p * 2 + 1] -= offsetY
                }
                warpAlignedFace(cropBitmap, origKps)
            } else {
                Bitmap.createScaledBitmap(cropBitmap, FACE_REC_SIZE, FACE_REC_SIZE, true)
            }
            try {
                sessionPool.withSession(recSpec) { recSession ->
                    runFaceEmbedding(recSession, aligned)
                }
            } finally {
                if (aligned !== cropBitmap) aligned.recycle()
            }
        } finally {
            if (padded !== cropBitmap) padded.recycle()
        }
    }

    private suspend fun detectSeedFacesRaw(
        cropBitmap: Bitmap,
        detSpec: AiModelFileSpec
    ): List<FaceCandidate> {
        val (padded, _, _) = padCropForDetection(cropBitmap)
        return try {
            detectFacesRaw(padded, detSpec, scoreThreshold = SEED_SCORE_THRESHOLD)
        } finally {
            if (padded !== cropBitmap) padded.recycle()
        }
    }

    private fun padCropForDetection(cropBitmap: Bitmap): Triple<Bitmap, Float, Float> {
        val w = cropBitmap.width.coerceAtLeast(1)
        val h = cropBitmap.height.coerceAtLeast(1)
        if (maxOf(w, h) >= DET_INPUT_SIZE) return Triple(cropBitmap, 0f, 0f)
        val padSide = (maxOf(w, h) * 2).coerceAtLeast(320)
        val canvasBmp = Bitmap.createBitmap(padSide, padSide, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBmp)
        canvas.drawColor(0xFF1E1E1E.toInt())
        val ox = ((padSide - w) / 2f)
        val oy = ((padSide - h) / 2f)
        canvas.drawBitmap(cropBitmap, ox, oy, null)
        return Triple(canvasBmp, ox, oy)
    }

    private suspend fun detectFacesRaw(
        sourceBitmap: Bitmap,
        detSpec: AiModelFileSpec = AiModelCatalog.SCRFD_DET,
        scoreThreshold: Float = SCORE_THRESHOLD
    ): List<FaceCandidate> {
        val env = sessionPool.env()
        val lb = BitmapAiUtils.letterboxTopLeft(sourceBitmap, DET_INPUT_SIZE)

        val candidates = mutableListOf<FaceCandidate>()
        try {
            val pixels = IntArray(DET_INPUT_SIZE * DET_INPUT_SIZE)
            lb.bitmap.getPixels(pixels, 0, DET_INPUT_SIZE, 0, 0, DET_INPUT_SIZE, DET_INPUT_SIZE)

            val plane = DET_INPUT_SIZE * DET_INPUT_SIZE
            val fb = ByteBuffer.allocateDirect(3 * plane * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            // InsightFace SCRFD: RGB mean=127.5, std=128.0, NCHW
            val invStd = 1f / 128.0f
            for (c in 0..2) {
                val shift = when (c) {
                    0 -> 16
                    1 -> 8
                    else -> 0
                }
                for (i in 0 until plane) {
                    fb.put((((pixels[i] shr shift) and 0xFF) - 127.5f) * invStd)
                }
            }
            fb.rewind()

            sessionPool.withSession(detSpec) { detSession ->
                val inName = detSession.inputNames.first()
                OnnxTensor.createTensor(
                    env,
                    fb,
                    longArrayOf(1L, 3L, DET_INPUT_SIZE.toLong(), DET_INPUT_SIZE.toLong())
                ).use { inputTensor ->
                    detSession.run(mapOf(inName to inputTensor)).use { outputs ->
                        decodeScrfdOutputs(outputs, lb.scale, scoreThreshold, candidates)
                    }
                }
            }
        } finally {
            lb.bitmap.recycle()
        }

        if (candidates.isEmpty()) return emptyList()
        candidates.sortByDescending { it.score }
        val kept = mutableListOf<FaceCandidate>()
        for (c in candidates) {
            val overlaps = kept.any { k ->
                BitmapAiUtils.iou(c.x1, c.y1, c.x2, c.y2, k.x1, k.y1, k.x2, k.y2) >= NMS_IOU
            }
            if (!overlaps) kept += c
        }
        return kept
    }

    private fun decodeScrfdOutputs(
        outputs: OrtSession.Result,
        scale: Float,
        scoreThreshold: Float,
        out: MutableList<FaceCandidate>
    ) {
        val scoresByAnchors = mutableMapOf<Int, FloatArray>()
        val bboxesByAnchors = mutableMapOf<Int, FloatArray>()
        val kpsByAnchors = mutableMapOf<Int, FloatArray>()

        for (entry in outputs) {
            val tensor = entry.value as? OnnxTensor ?: continue
            val shape = (tensor.info as TensorInfo).shape ?: continue
            val cols = shape.lastOrNull()?.toInt() ?: continue
            val rows = (shape.dropLast(1).fold(1L) { a, b -> a * b }).toInt()
            val fb = tensor.floatBuffer
            val arr = FloatArray(fb.remaining())
            fb.get(arr)
            when (cols) {
                1 -> scoresByAnchors[rows] = arr
                4 -> bboxesByAnchors[rows] = arr
                10 -> kpsByAnchors[rows] = arr
            }
        }

        val strides = intArrayOf(8, 16, 32)
        for (stride in strides) {
            val grid = DET_INPUT_SIZE / stride
            val expectedRows = grid * grid * ANCHORS_PER_CELL
            val scores = scoresByAnchors[expectedRows] ?: continue
            val bboxes = bboxesByAnchors[expectedRows] ?: continue
            val kps = kpsByAnchors[expectedRows] ?: continue

            for (idx in 0 until expectedRows) {
                val score = scores[idx]
                if (score < scoreThreshold) continue

                val cell = idx / ANCHORS_PER_CELL
                val row = cell / grid
                val col = cell % grid
                val cx = col * stride.toFloat()
                val cy = row * stride.toFloat()

                val bOff = idx * 4
                val bx1 = cx - bboxes[bOff] * stride
                val by1 = cy - bboxes[bOff + 1] * stride
                val bx2 = cx + bboxes[bOff + 2] * stride
                val by2 = cy + bboxes[bOff + 3] * stride

                if ((bx2 - bx1) < MIN_FACE_PX_640 || (by2 - by1) < MIN_FACE_PX_640) continue

                val kOff = idx * 10
                val pts = FloatArray(10)
                for (p in 0 until 5) {
                    pts[p * 2] = (cx + kps[kOff + p * 2] * stride) / scale
                    pts[p * 2 + 1] = (cy + kps[kOff + p * 2 + 1] * stride) / scale
                }
                out += FaceCandidate(
                    x1 = bx1 / scale,
                    y1 = by1 / scale,
                    x2 = bx2 / scale,
                    y2 = by2 / scale,
                    score = score,
                    kps = pts
                )
            }
        }
    }

    private fun warpAlignedFace(src: Bitmap, kps: FloatArray): Bitmap {
        val params = BitmapAiUtils.estimateSimilarityTransform(kps, ARCFACE_DST_112)
        val matrix = Matrix().apply {
            setValues(
                floatArrayOf(
                    params[0], -params[1], params[2],
                    params[1], params[0], params[3],
                    0f, 0f, 1f
                )
            )
        }
        val out = Bitmap.createBitmap(FACE_REC_SIZE, FACE_REC_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(src, matrix, paint)
        return out
    }

    private fun runFaceEmbedding(session: OrtSession, aligned112: Bitmap): FloatArray {
        val env = sessionPool.env()
        val pixels = IntArray(FACE_REC_SIZE * FACE_REC_SIZE)
        aligned112.getPixels(pixels, 0, FACE_REC_SIZE, 0, 0, FACE_REC_SIZE, FACE_REC_SIZE)
        val plane = FACE_REC_SIZE * FACE_REC_SIZE
        val fb = ByteBuffer.allocateDirect(3 * plane * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val inv1275 = 1f / 127.5f
        for (c in 0..2) {
            val shift = when (c) {
                0 -> 16
                1 -> 8
                else -> 0
            }
            for (i in 0 until plane) {
                fb.put(((pixels[i] shr shift) and 0xFF) * inv1275 - 1f)
            }
        }
        fb.rewind()

        val inName = session.inputNames.first()
        return OnnxTensor.createTensor(
            env,
            fb,
            longArrayOf(1L, 3L, FACE_REC_SIZE.toLong(), FACE_REC_SIZE.toLong())
        ).use { tensor ->
            session.run(mapOf(inName to tensor)).use { res ->
                val outBuf = (res[0] as OnnxTensor).floatBuffer
                val emb = FloatArray(outBuf.remaining())
                outBuf.get(emb)
                CompactVectorStore.l2Normalize(emb)
            }
        }
    }

    private fun detSpecForTier(tier: AiVisionTier): AiModelFileSpec = when (tier) {
        AiVisionTier.LIGHTWEIGHT -> AiModelCatalog.SCRFD_DET
        AiVisionTier.BALANCED, AiVisionTier.FLAGSHIP -> AiModelCatalog.SCRFD_DET_10G
    }

    private fun recSpecForTier(tier: AiVisionTier): AiModelFileSpec = when (tier) {
        AiVisionTier.LIGHTWEIGHT -> AiModelCatalog.MOBILE_FACENET
        AiVisionTier.BALANCED -> AiModelCatalog.ARCFACE_R50
        AiVisionTier.FLAGSHIP -> AiModelCatalog.GLINTR100
    }

    companion object {
        const val DET_INPUT_SIZE = 640
        const val FACE_REC_SIZE = 112
        const val FACE_EMBEDDING_DIM = 512
        private const val ANCHORS_PER_CELL = 2
        private const val SCORE_THRESHOLD = 0.60f
        private const val SEED_SCORE_THRESHOLD = 0.42f
        private const val NMS_IOU = 0.40f
        private const val MIN_FACE_PX_640 = 28f
        private const val MIN_LAPLACIAN_SHARPNESS = 14f
        private const val MAX_FACES_PER_IMAGE = 12

        // Standard InsightFace ArcFace 112x112 5-point reference coordinates.
        private val ARCFACE_DST_112 = floatArrayOf(
            38.2946f, 51.6963f,
            73.5318f, 51.5014f,
            56.0252f, 71.7366f,
            41.5493f, 92.3655f,
            70.7299f, 92.2041f
        )

        /**
         * Estimates how frontal (non-profile, non-tilted) a 5-point SCRFD face is on `[0f, 1f]`.
         * Keypoint order: left-eye, right-eye, nose, left-mouth, right-mouth.
         */
        fun computeFrontalScore(
            kps: FloatArray,
            boxW: Float,
            boxH: Float
        ): Float {
            if (kps.size < 10) return 0f
            val lx = kps[0]; val ly = kps[1]
            val rx = kps[2]; val ry = kps[3]
            val nx = kps[4]; val ny = kps[5]
            val mlx = kps[6]; val mly = kps[7]
            val mrx = kps[8]; val mry = kps[9]

            val eyeDx = rx - lx
            val eyeDy = ry - ly
            val eyeDist = hypot(eyeDx, eyeDy)
            if (eyeDist < 4f) return 0f

            // Unit eye axis u (left->right) and downward normal v.
            val ux = eyeDx / eyeDist
            val uy = eyeDy / eyeDist
            val vx = -uy
            val vy = ux

            // 1) Yaw via nose horizontal symmetry between both eyes (0.5 = dead center).
            val noseProj = ((nx - lx) * ux + (ny - ly) * uy) / eyeDist
            val yawDev = abs(noseProj - 0.5f)
            val yawScore = ((0.36f - yawDev) / (0.36f - 0.08f)).coerceIn(0f, 1f)

            // 2) Mouth midpoint horizontal symmetry.
            val mouthMidX = (mlx + mrx) * 0.5f
            val mouthMidY = (mly + mry) * 0.5f
            val mouthProj = ((mouthMidX - lx) * ux + (mouthMidY - ly) * uy) / eyeDist
            val mouthYawDev = abs(mouthProj - 0.5f)
            val mouthYawScore = ((0.38f - mouthYawDev) / (0.38f - 0.10f)).coerceIn(0f, 1f)

            // 3) Roll (in-plane head tilt) in degrees.
            val rollDeg = abs(Math.toDegrees(atan2(eyeDy.toDouble(), eyeDx.toDouble()))).toFloat()
            val rollScore = ((38f - rollDeg) / (38f - 12f)).coerceIn(0f, 1f)

            // 4) Pitch via nose vertical position between eye line and mouth line.
            val noseVert = ((nx - lx) * vx + (ny - ly) * vy) / eyeDist
            val mouthVert = ((mouthMidX - lx) * vx + (mouthMidY - ly) * vy) / eyeDist
            val pitchScore = if (mouthVert <= 0.25f) {
                0f
            } else {
                val ratio = noseVert / mouthVert
                val pitchDev = abs(ratio - 0.52f)
                ((0.34f - pitchDev) / (0.34f - 0.12f)).coerceIn(0f, 1f)
            }

            // 5) Face pixel size & aspect sanity.
            val minSide = minOf(boxW, boxH)
            val sizeScore = ((minSide - 24f) / 48f).coerceIn(0f, 1f)

            val combined = (
                yawScore * 0.45f +
                    mouthYawScore * 0.20f +
                    rollScore * 0.15f +
                    pitchScore * 0.10f +
                    sizeScore * 0.10f
                ).coerceIn(0f, 1f)

            // Hard cap when yaw, extreme pitch (chin-up/top-down), or heavy roll indicates non-frontal.
            return if (yawScore < 0.35f || pitchScore < 0.35f || rollScore < 0.35f) {
                minOf(combined, 0.45f)
            } else {
                combined
            }
        }
    }
}
