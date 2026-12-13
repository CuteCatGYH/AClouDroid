package app.acloudroid.qwq.feature.photos.ai.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import app.acloudroid.qwq.feature.photos.ai.model.AiModelCatalog
import app.acloudroid.qwq.feature.photos.ai.store.CompactVectorStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * DINOv2-Base INT8 (`768-dim` `[CLS]` embedding) ONNX wrapper for fine-grained individual pet
 * visual Re-ID (coat markings, ear shapes, muzzle patterns) beyond species-level semantics.
 */
class DinoV2Engine(
    private val sessionPool: AiSessionPool
) {
    suspend fun encodeImage(bitmap: Bitmap): FloatArray = withContext(Dispatchers.Default) {
        val env = sessionPool.env()
        val resized = if (bitmap.width == IMAGE_SIZE && bitmap.height == IMAGE_SIZE) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, IMAGE_SIZE, IMAGE_SIZE, true)
        }
        try {
            val pixels = IntArray(IMAGE_SIZE * IMAGE_SIZE)
            resized.getPixels(pixels, 0, IMAGE_SIZE, 0, 0, IMAGE_SIZE, IMAGE_SIZE)

            val planeSize = IMAGE_SIZE * IMAGE_SIZE
            val fb = ByteBuffer.allocateDirect(3 * planeSize * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            // DINOv2 ImageNet normalization: RGB mean=[0.485, 0.456, 0.406], std=[0.229, 0.224, 0.225]
            val inv255 = 1f / 255f
            val means = floatArrayOf(0.485f, 0.456f, 0.406f)
            val stds = floatArrayOf(0.229f, 0.224f, 0.225f)
            val shifts = intArrayOf(16, 8, 0)
            for (c in 0..2) {
                val m = means[c]
                val s = stds[c]
                val sh = shifts[c]
                for (i in 0 until planeSize) {
                    fb.put((((pixels[i] shr sh) and 0xFF) * inv255 - m) / s)
                }
            }
            fb.rewind()

            sessionPool.withSession(AiModelCatalog.DINOV2_BASE_PET) { session ->
                val inputName = session.inputNames.firstOrNull { it.contains("pixel") }
                    ?: session.inputNames.first()
                OnnxTensor.createTensor(
                    env,
                    fb,
                    longArrayOf(1L, 3L, IMAGE_SIZE.toLong(), IMAGE_SIZE.toLong())
                ).use { tensor ->
                    session.run(mapOf(inputName to tensor)).use { result ->
                        val emb = extractClsEmbedding(result)
                        CompactVectorStore.l2Normalize(emb)
                    }
                }
            }
        } finally {
            if (resized !== bitmap) resized.recycle()
        }
    }

    private fun extractClsEmbedding(result: OrtSession.Result): FloatArray {
        val poolOpt = result.get("pooler_output")
        if (poolOpt.isPresent && poolOpt.get() is OnnxTensor) {
            val tensor = poolOpt.get() as OnnxTensor
            val shape = (tensor.info as TensorInfo).shape
            if (shape != null && shape.size == 2 && shape[1] == DIM.toLong()) {
                val fb = tensor.floatBuffer
                val arr = FloatArray(DIM)
                fb.get(arr)
                return arr
            }
        }
        val lhsOpt = result.get("last_hidden_state")
        val tensor = (if (lhsOpt.isPresent) lhsOpt.get() else result[0]) as OnnxTensor
        val fb = tensor.floatBuffer
        val out = FloatArray(minOf(DIM, fb.remaining()))
        // Token index 0 is the DINOv2 [CLS] representation.
        fb.get(out)
        return out
    }

    companion object {
        const val IMAGE_SIZE = 224
        const val DIM = 768
    }
}
