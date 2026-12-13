package app.acloudroid.qwq.feature.photos.ai.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.graphics.Bitmap
import app.acloudroid.qwq.feature.photos.ai.model.AiModelCatalog
import app.acloudroid.qwq.feature.photos.ai.model.AiModelManager
import app.acloudroid.qwq.feature.photos.ai.store.CompactVectorStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * SigLIP 2 Base (224x224, 768-dim) Vision + Text ONNX runtime wrapper.
 *
 * Uses `vision_model_int8.onnx` for background gallery/pet embeddings and lazily initializes
 * `text_model_int8.onnx` + [GemmaBpeTokenizer] only for foreground semantic text queries.
 */
class SigLip2Engine(
    private val modelManager: AiModelManager,
    private val sessionPool: AiSessionPool
) {
    private val tokenizerMutex = Mutex()

    @Volatile
    private var cachedTokenizer: GemmaBpeTokenizer? = null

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
            val floatCount = 3 * planeSize
            val direct = ByteBuffer.allocateDirect(floatCount * 4).order(ByteOrder.nativeOrder())
            val fb = direct.asFloatBuffer()
            // NCHW layout normalized with SigLIP mean=[0.5, 0.5, 0.5], std=[0.5, 0.5, 0.5]
            val inv1275 = 1f / 127.5f
            for (c in 0..2) {
                val shift = when (c) {
                    0 -> 16 // R
                    1 -> 8  // G
                    else -> 0 // B
                }
                for (i in 0 until planeSize) {
                    val ch = (pixels[i] shr shift) and 0xFF
                    fb.put(ch * inv1275 - 1f)
                }
            }
            fb.rewind()

            sessionPool.withSession(AiModelCatalog.SIGLIP2_VISION) { session ->
                val inputName = session.inputNames.firstOrNull { it.contains("pixel") }
                    ?: session.inputNames.first()
                OnnxTensor.createTensor(
                    env,
                    fb,
                    longArrayOf(1L, 3L, IMAGE_SIZE.toLong(), IMAGE_SIZE.toLong())
                ).use { inputTensor ->
                    session.run(mapOf(inputName to inputTensor)).use { result ->
                        val emb = extractPooledEmbedding(result)
                        CompactVectorStore.l2Normalize(emb)
                    }
                }
            }
        } finally {
            if (resized !== bitmap) {
                resized.recycle()
            }
        }
    }

    suspend fun encodeText(query: String): FloatArray = withContext(Dispatchers.Default) {
        val tokenizer = getOrLoadTokenizer()
        val ids = tokenizer.encode(query, GemmaBpeTokenizer.DEFAULT_MAX_LENGTH)
        val env = sessionPool.env()

        val idBuf = ByteBuffer.allocateDirect(ids.size * 8).order(ByteOrder.nativeOrder())
        val lb = idBuf.asLongBuffer()
        lb.put(ids)
        lb.rewind()

        sessionPool.withSession(AiModelCatalog.SIGLIP2_TEXT) { session ->
            val inputNames = session.inputNames
            val primaryName = inputNames.firstOrNull { it.contains("input_ids") } ?: inputNames.first()
            val tensors = mutableMapOf<String, OnnxTensor>()
            try {
                val idsTensor = OnnxTensor.createTensor(env, lb, longArrayOf(1L, ids.size.toLong()))
                tensors[primaryName] = idsTensor

                if (inputNames.contains("attention_mask")) {
                    val mask = LongArray(ids.size) { 1L }
                    val maskBuf = ByteBuffer.allocateDirect(mask.size * 8).order(ByteOrder.nativeOrder()).asLongBuffer()
                    maskBuf.put(mask).rewind()
                    tensors["attention_mask"] = OnnxTensor.createTensor(env, maskBuf, longArrayOf(1L, ids.size.toLong()))
                }

                session.run(tensors).use { result ->
                    val emb = extractPooledEmbedding(result)
                    CompactVectorStore.l2Normalize(emb)
                }
            } finally {
                tensors.values.forEach { runCatching { it.close() } }
            }
        }
    }

    suspend fun ensureTextReady() {
        getOrLoadTokenizer()
        sessionPool.withSession(AiModelCatalog.SIGLIP2_TEXT) { }
    }

    fun releaseTextResources() {
        cachedTokenizer = null
    }

    private suspend fun getOrLoadTokenizer(): GemmaBpeTokenizer =
        cachedTokenizer ?: tokenizerMutex.withLock {
            cachedTokenizer ?: withContext(Dispatchers.IO) {
                val file = modelManager.modelFile(AiModelCatalog.SIGLIP2_TOKENIZER)
                require(file.exists() && file.length() > 0L) {
                    "SigLIP2 tokenizer.model is not downloaded"
                }
                GemmaBpeTokenizer.fromTokenizerModelFile(file).also { cachedTokenizer = it }
            }
        }

    private fun extractPooledEmbedding(result: OrtSession.Result): FloatArray {
        val preferredOrder = listOf("pooler_output", "image_embeds", "text_embeds")
        var chosen: OnnxTensor? = null
        for (name in preferredOrder) {
            val opt = result.get(name)
            if (opt.isPresent && opt.get() is OnnxTensor) {
                chosen = opt.get() as OnnxTensor
                break
            }
        }
        if (chosen == null) {
            for (entry in result) {
                val tensor = entry.value as? OnnxTensor ?: continue
                val shape = (tensor.info as TensorInfo).shape
                if (shape != null && shape.size == 2 && shape[1] >= 256L) {
                    chosen = tensor
                    break
                }
            }
        }
        val tensor = chosen ?: (result[0] as OnnxTensor)
        val fb = tensor.floatBuffer
        val out = FloatArray(fb.remaining())
        fb.get(out)
        if (out.size > CompactVectorStore.DEFAULT_DIM && fb.capacity() > CompactVectorStore.DEFAULT_DIM) {
            // Fallback if a model returned [1, seq, 768] instead of [1, 768]: take final token slice.
            return out.copyOfRange(out.size - CompactVectorStore.DEFAULT_DIM, out.size)
        }
        return out
    }

    companion object {
        const val IMAGE_SIZE = 224
    }
}
