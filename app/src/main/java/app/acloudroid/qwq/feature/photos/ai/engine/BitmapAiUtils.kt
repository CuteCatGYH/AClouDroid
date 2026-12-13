package app.acloudroid.qwq.feature.photos.ai.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

internal data class LetterboxResult(
    val bitmap: Bitmap,
    val scale: Float,
    val padX: Float,
    val padY: Float
)

internal object BitmapAiUtils {

    fun letterboxTopLeft(src: Bitmap, targetSize: Int, padColor: Int = Color.BLACK): LetterboxResult {
        val w = src.width.coerceAtLeast(1)
        val h = src.height.coerceAtLeast(1)
        val scale = minOf(targetSize.toFloat() / w, targetSize.toFloat() / h)
        val newW = (w * scale).toInt().coerceIn(1, targetSize)
        val newH = (h * scale).toInt().coerceIn(1, targetSize)
        val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        out.eraseColor(padColor)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, Rect(0, 0, w, h), Rect(0, 0, newW, newH), paint)
        return LetterboxResult(out, scale, 0f, 0f)
    }

    /**
     * Estimates perceptual sharpness via 3x3 Laplacian variance on the grayscale crop.
     * Higher means sharper; heavily blurred faces (< ~18f) are rejected before clustering.
     */
    fun laplacianVariance(bitmap: Bitmap): Float {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 4 || h < 4) return 0f
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val gray = FloatArray(w * h)
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            gray[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }
        var count = 0
        var sum = 0.0
        var sumSq = 0.0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val lap = 4.0 * gray[idx] -
                    gray[idx - 1] - gray[idx + 1] -
                    gray[idx - w] - gray[idx + w]
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0f
        val mean = sum / count
        return (sumSq / count - mean * mean).toFloat().coerceAtLeast(0f)
    }

    /**
     * Computes 2D similarity transformation matrix parameters `[a, b, tx, ty]` such that:
     *   dstX = a * srcX - b * srcY + tx
     *   dstY = b * srcX + a * srcY + ty
     * fitting [srcPts] (length 10: x0,y0..x4,y4) onto [dstPts] via closed-form Procrustes / Umeyama.
     */
    fun estimateSimilarityTransform(srcPts: FloatArray, dstPts: FloatArray): FloatArray {
        val n = minOf(srcPts.size, dstPts.size) / 2
        if (n < 2) return floatArrayOf(1f, 0f, 0f, 0f)

        var sxMean = 0.0
        var syMean = 0.0
        var dxMean = 0.0
        var dyMean = 0.0
        for (i in 0 until n) {
            sxMean += srcPts[i * 2]
            syMean += srcPts[i * 2 + 1]
            dxMean += dstPts[i * 2]
            dyMean += dstPts[i * 2 + 1]
        }
        sxMean /= n
        syMean /= n
        dxMean /= n
        dyMean /= n

        var varSrc = 0.0
        var sumCos = 0.0
        var sumSin = 0.0
        for (i in 0 until n) {
            val sx = srcPts[i * 2] - sxMean
            val sy = srcPts[i * 2 + 1] - syMean
            val dx = dstPts[i * 2] - dxMean
            val dy = dstPts[i * 2 + 1] - dyMean
            varSrc += sx * sx + sy * sy
            sumCos += sx * dx + sy * dy
            sumSin += sx * dy - sy * dx
        }
        if (varSrc <= 1e-9) return floatArrayOf(1f, 0f, 0f, 0f)
        val a = (sumCos / varSrc).toFloat()
        val b = (sumSin / varSrc).toFloat()
        val tx = (dxMean - (a * sxMean - b * syMean)).toFloat()
        val ty = (dyMean - (b * sxMean + a * syMean)).toFloat()
        return floatArrayOf(a, b, tx, ty)
    }

    fun iou(
        x1a: Float, y1a: Float, x2a: Float, y2a: Float,
        x1b: Float, y1b: Float, x2b: Float, y2b: Float
    ): Float {
        val interX1 = maxOf(x1a, x1b)
        val interY1 = maxOf(y1a, y1b)
        val interX2 = minOf(x2a, x2b)
        val interY2 = minOf(y2a, y2b)
        val interW = (interX2 - interX1).coerceAtLeast(0f)
        val interH = (interY2 - interY1).coerceAtLeast(0f)
        val inter = interW * interH
        if (inter <= 0f) return 0f
        val areaA = (x2a - x1a).coerceAtLeast(0f) * (y2a - y1a).coerceAtLeast(0f)
        val areaB = (x2b - x1b).coerceAtLeast(0f) * (y2b - y1b).coerceAtLeast(0f)
        val union = areaA + areaB - inter
        return if (union <= 0f) 0f else inter / union
    }
}
