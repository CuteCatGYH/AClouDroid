package app.acloudroid.qwq.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * Memory-safe Bitmap decoder using two-pass bounds inspection (`inJustDecodeBounds`) and
 * power-of-two subsampling (`inSampleSize`) so huge remote or non-JPEG assets cannot OOM ART.
 */
object BoundedBitmapDecoder {

    fun computeInSampleSize(width: Int, height: Int, maxLongEdge: Int): Int {
        if (width <= 0 || height <= 0 || maxLongEdge <= 0) return 1
        var sample = 1
        var curMax = maxOf(width, height)
        while (curMax / sample > maxLongEdge) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    fun decodeSampledBitmap(bytes: ByteArray, maxLongEdge: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxLongEdge)
            inJustDecodeBounds = false
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }
}
