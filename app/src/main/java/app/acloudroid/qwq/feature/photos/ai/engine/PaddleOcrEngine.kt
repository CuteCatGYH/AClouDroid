package app.acloudroid.qwq.feature.photos.ai.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import app.acloudroid.qwq.feature.photos.ai.model.AiModelCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

internal data class OcrTextBox(
    val x1: Int,
    val y1: Int,
    val x2: Int,
    val y2: Int
)

/**
 * Pure-Kotlin offline Chinese + English OCR engine backed by RapidOCR `PP-OCRv4` ONNX models.
 *
 * Reads the character table directly from `ch_PP-OCRv4_rec_infer.onnx` custom metadata (`character`),
 * skips recognition completely when DBNet detection finds zero text boxes, and rotates vertical/180°
 * crops using `ch_ppocr_mobile_v2.0_cls_infer.onnx` before CRNN + CTC decoding.
 */
class PaddleOcrEngine(
    private val sessionPool: AiSessionPool
) {
    private val dictMutex = Mutex()

    @Volatile
    private var cachedDict: List<String>? = null

    suspend fun recognizeText(
        sourceBitmap: Bitmap,
        highRes: Boolean = false
    ): String = withContext(Dispatchers.Default) {
        val workBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && sourceBitmap.config == Bitmap.Config.HARDWARE) {
            sourceBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: sourceBitmap
        } else {
            sourceBitmap
        }
        try {
            recognizeTextInternal(workBitmap, highRes)
        } finally {
            if (workBitmap !== sourceBitmap) workBitmap.recycle()
        }
    }

    private suspend fun recognizeTextInternal(
        sourceBitmap: Bitmap,
        highRes: Boolean
    ): String {
        val env = sessionPool.env()

        val detMaxSide = if (highRes) HD_DET_MAX_SIDE else DET_MAX_SIDE
        val recMaxW = if (highRes) HD_REC_MAX_W else REC_MAX_W
        val maxBoxes = if (highRes) HD_MAX_OCR_BOXES else MAX_OCR_BOXES
        val lineBucketPx = if (highRes) 24 else 16

        val srcW = sourceBitmap.width.coerceAtLeast(1)
        val srcH = sourceBitmap.height.coerceAtLeast(1)
        val ratio = minOf(1f, detMaxSide.toFloat() / maxOf(srcW, srcH))
        val detW = (((srcW * ratio).roundToInt().coerceAtLeast(32) + 31) / 32) * 32
        val detH = (((srcH * ratio).roundToInt().coerceAtLeast(32) + 31) / 32) * 32

        val scaled = Bitmap.createScaledBitmap(sourceBitmap, detW, detH, true)
        val boxesInDet: List<OcrTextBox> = try {
            val pixels = IntArray(detW * detH)
            scaled.getPixels(pixels, 0, detW, 0, 0, detW, detH)
            val plane = detW * detH
            val fb = ByteBuffer.allocateDirect(3 * plane * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            // PP-OCRv4 Det: BGR with ImageNet mean/std
            val inv255 = 1f / 255f
            val means = floatArrayOf(0.485f, 0.456f, 0.406f)
            val stds = floatArrayOf(0.229f, 0.224f, 0.225f)
            val shifts = intArrayOf(0, 8, 16)
            for (c in 0..2) {
                val m = means[c]
                val s = stds[c]
                val sh = shifts[c]
                for (i in 0 until plane) {
                    fb.put((((pixels[i] shr sh) and 0xFF) * inv255 - m) / s)
                }
            }
            fb.rewind()

            val probMap = sessionPool.withSession(AiModelCatalog.OCR_DET) { detSession ->
                val inName = detSession.inputNames.first()
                OnnxTensor.createTensor(
                    env,
                    fb,
                    longArrayOf(1L, 3L, detH.toLong(), detW.toLong())
                ).use { tensor ->
                    detSession.run(mapOf(inName to tensor)).use { res ->
                        val outBuf = (res[0] as OnnxTensor).floatBuffer
                        val arr = FloatArray(outBuf.remaining())
                        outBuf.get(arr)
                        arr
                    }
                }
            }
            extractTextBoxes(probMap, detW, detH, lineBucketPx = lineBucketPx)
        } finally {
            if (scaled !== sourceBitmap) scaled.recycle()
        }

        if (boxesInDet.isEmpty()) return ""

        val scaleX = srcW.toFloat() / detW
        val scaleY = srcH.toFloat() / detH
        return sessionPool.withSession(AiModelCatalog.OCR_REC) { recSession ->
            sessionPool.withSession(AiModelCatalog.OCR_CLS) { clsSession ->
                val dict = getOrLoadDictionary(recSession.metadata?.customMetadata?.get("character"))

                val lines = mutableListOf<String>()
                for (b in boxesInDet.take(maxBoxes)) {
                    val sx1 = (b.x1 * scaleX).toInt().coerceIn(0, srcW - 1)
                    val sy1 = (b.y1 * scaleY).toInt().coerceIn(0, srcH - 1)
                    val sx2 = (b.x2 * scaleX).toInt().coerceIn(sx1 + 1, srcW)
                    val sy2 = (b.y2 * scaleY).toInt().coerceIn(sy1 + 1, srcH)
                    if (sx2 - sx1 < 4 || sy2 - sy1 < 4) continue

                    var crop = Bitmap.createBitmap(sourceBitmap, sx1, sy1, sx2 - sx1, sy2 - sy1)
                    try {
                        if (crop.height > crop.width * 1.5f) {
                            val rot = Matrix().apply { postRotate(-90f) }
                            val rotated = Bitmap.createBitmap(crop, 0, 0, crop.width, crop.height, rot, true)
                            if (crop !== sourceBitmap && rotated !== crop) crop.recycle()
                            crop = rotated
                        }
                        if (shouldFlip180(clsSession, crop)) {
                            val flip = Matrix().apply { postRotate(180f) }
                            val flipped = Bitmap.createBitmap(crop, 0, 0, crop.width, crop.height, flip, true)
                            if (crop !== sourceBitmap && flipped !== crop) crop.recycle()
                            crop = flipped
                        }
                        val text = runCtcRec(recSession, crop, dict, recMaxW).trim()
                        if (text.isNotEmpty()) {
                            lines += text
                        }
                    } finally {
                        if (crop !== sourceBitmap) crop.recycle()
                    }
                }
                lines.joinToString("\n")
            }
        }
    }

    private fun shouldFlip180(clsSession: ai.onnxruntime.OrtSession, crop: Bitmap): Boolean {
        val env = sessionPool.env()
        val targetW = ((crop.width.toFloat() / crop.height.coerceAtLeast(1)) * CLS_H).roundToInt().coerceIn(16, CLS_W)
        val resized = Bitmap.createScaledBitmap(crop, targetW, CLS_H, true)
        return try {
            val plane = CLS_H * CLS_W
            val buf = ByteBuffer.allocateDirect(3 * plane * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val pixels = IntArray(targetW * CLS_H)
            resized.getPixels(pixels, 0, targetW, 0, 0, targetW, CLS_H)
            val inv1275 = 1f / 127.5f
            val shifts = intArrayOf(0, 8, 16)
            for (c in 0..2) {
                val sh = shifts[c]
                for (y in 0 until CLS_H) {
                    val row = y * targetW
                    for (x in 0 until CLS_W) {
                        val v = if (x < targetW) ((pixels[row + x] shr sh) and 0xFF) * inv1275 - 1f else 0f
                        buf.put(v)
                    }
                }
            }
            buf.rewind()
            val inName = clsSession.inputNames.first()
            OnnxTensor.createTensor(
                env,
                buf,
                longArrayOf(1L, 3L, CLS_H.toLong(), CLS_W.toLong())
            ).use { tensor ->
                clsSession.run(mapOf(inName to tensor)).use { res ->
                    val out = (res[0] as OnnxTensor).floatBuffer
                    if (out.remaining() >= 2) {
                        val p0 = out.get(0)
                        val p180 = out.get(1)
                        p180 > p0 && p180 > 0.90f
                    } else false
                }
            }
        } finally {
            if (resized !== crop) resized.recycle()
        }
    }

    private fun runCtcRec(
        recSession: ai.onnxruntime.OrtSession,
        crop: Bitmap,
        dict: List<String>,
        recMaxW: Int = REC_MAX_W
    ): String {
        val env = sessionPool.env()
        val recW = ((crop.width.toFloat() / crop.height.coerceAtLeast(1)) * REC_H).roundToInt().coerceIn(16, recMaxW)
        val resized = Bitmap.createScaledBitmap(crop, recW, REC_H, true)
        try {
            val pixels = IntArray(recW * REC_H)
            resized.getPixels(pixels, 0, recW, 0, 0, recW, REC_H)
            val plane = REC_H * recW
            val buf = ByteBuffer.allocateDirect(3 * plane * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            val inv1275 = 1f / 127.5f
            val shifts = intArrayOf(0, 8, 16)
            for (c in 0..2) {
                val sh = shifts[c]
                for (i in 0 until plane) {
                    buf.put(((pixels[i] shr sh) and 0xFF) * inv1275 - 1f)
                }
            }
            buf.rewind()

            val inName = recSession.inputNames.first()
            return OnnxTensor.createTensor(
                env,
                buf,
                longArrayOf(1L, 3L, REC_H.toLong(), recW.toLong())
            ).use { tensor ->
                recSession.run(mapOf(inName to tensor)).use { res ->
                    val outTensor = res[0] as OnnxTensor
                    val shape = (outTensor.info as TensorInfo).shape
                    val classCount = shape.lastOrNull()?.toInt() ?: (dict.size + 2)
                    val outBuf = outTensor.floatBuffer
                    val arr = FloatArray(outBuf.remaining())
                    outBuf.get(arr)
                    decodeCtcGreedy(arr, classCount, dict)
                }
            }
        } finally {
            if (resized !== crop) resized.recycle()
        }
    }

    private suspend fun getOrLoadDictionary(rawMeta: String?): List<String> =
        cachedDict ?: dictMutex.withLock {
            cachedDict ?: rawMeta
                ?.split('\n')
                ?.let { raw ->
                    // Strip trailing empty newline only if present; preserve entries verbatim.
                    if (raw.isNotEmpty() && raw.last().isEmpty()) raw.dropLast(1) else raw
                }
                .orEmpty()
                .also { cachedDict = it }
        }

    companion object {
        private const val DET_MAX_SIDE = 640
        private const val HD_DET_MAX_SIDE = 1280
        private const val REC_H = 48
        private const val REC_MAX_W = 320
        private const val HD_REC_MAX_W = 640
        private const val CLS_H = 48
        private const val CLS_W = 192
        private const val MAX_OCR_BOXES = 40
        private const val HD_MAX_OCR_BOXES = 120

        internal fun extractTextBoxes(
            probMap: FloatArray,
            width: Int,
            height: Int,
            thresh: Float = 0.30f,
            boxThresh: Float = 0.50f,
            unclipRatio: Float = 1.5f,
            lineBucketPx: Int = 16
        ): List<OcrTextBox> {
            val total = width * height
            if (probMap.size < total || width <= 0 || height <= 0) return emptyList()

            val visited = BooleanArray(total)
            val queue = IntArray(total)
            val rawBoxes = mutableListOf<OcrTextBox>()

            for (start in 0 until total) {
                if (visited[start] || probMap[start] <= thresh) continue
                visited[start] = true
                var head = 0
                var tail = 0
                queue[tail++] = start

                var minX = width
                var minY = height
                var maxX = 0
                var maxY = 0
                var probSum = 0.0
                var count = 0

                while (head < tail) {
                    val cur = queue[head++]
                    val x = cur % width
                    val y = cur / width
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    probSum += probMap[cur]
                    count++

                    for (dy in -1..1) {
                        val ny = y + dy
                        if (ny < 0 || ny >= height) continue
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val nx = x + dx
                            if (nx < 0 || nx >= width) continue
                            val nIdx = ny * width + nx
                            if (!visited[nIdx] && probMap[nIdx] > thresh) {
                                visited[nIdx] = true
                                queue[tail++] = nIdx
                            }
                        }
                    }
                }

                if (count < 10) continue
                if ((probSum / count) < boxThresh) continue
                val bw = (maxX - minX + 1).toFloat()
                val bh = (maxY - minY + 1).toFloat()
                if (bw < 4f || bh < 4f) continue

                val area = bw * bh
                val perimeter = 2f * (bw + bh)
                val expand = (area * unclipRatio / perimeter).roundToInt().coerceAtLeast(2)
                rawBoxes += OcrTextBox(
                    x1 = (minX - expand).coerceIn(0, width - 1),
                    y1 = (minY - expand).coerceIn(0, height - 1),
                    x2 = (maxX + expand + 1).coerceIn(1, width),
                    y2 = (maxY + expand + 1).coerceIn(1, height)
                )
            }

            return rawBoxes.sortedWith(compareBy<OcrTextBox> { it.y1 / lineBucketPx.coerceAtLeast(1) }.thenBy { it.x1 })
        }

        internal fun decodeCtcGreedy(
            logits: FloatArray,
            classCount: Int,
            dict: List<String>,
            minCharConfidence: Float = 0.35f
        ): String {
            if (classCount <= 1 || logits.size < classCount || dict.isEmpty()) return ""
            val steps = logits.size / classCount
            val sb = StringBuilder()
            var prevIdx = -1

            for (t in 0 until steps) {
                val base = t * classCount
                var bestIdx = 0
                var bestProb = logits[base]
                for (c in 1 until classCount) {
                    val p = logits[base + c]
                    if (p > bestProb) {
                        bestProb = p
                        bestIdx = c
                    }
                }
                if (bestIdx != 0 && bestIdx != prevIdx && bestProb >= minCharConfidence) {
                    val charIdx = bestIdx - 1
                    if (charIdx < dict.size) {
                        sb.append(dict[charIdx])
                    } else if (charIdx == dict.size) {
                        sb.append(' ')
                    }
                }
                prevIdx = bestIdx
            }
            return sb.toString()
        }
    }
}
