package app.acloudroid.qwq.feature.photos.ai.engine

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.util.Log
import app.acloudroid.qwq.feature.photos.ai.model.AiModelCatalog
import app.acloudroid.qwq.feature.photos.ai.model.AiModelFileSpec
import app.acloudroid.qwq.feature.photos.ai.model.AiModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Thread-safe manager of ONNX Runtime sessions with strict separation between background
 * indexing models and the large foreground [AiModelCatalog.SIGLIP2_TEXT] (~283 MB) encoder.
 */
class AiSessionPool(
    private val modelManager: AiModelManager
) {
    private val ortEnv: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val mutex = Mutex()
    private val sessions = mutableMapOf<String, OrtSession>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var textIdleJob: Job? = null

    fun env(): OrtEnvironment = ortEnv

    suspend fun getSession(spec: AiModelFileSpec): OrtSession = mutex.withLock {
        sessions[spec.id]?.let { existing ->
            if (spec.id == AiModelCatalog.SIGLIP2_TEXT.id) {
                scheduleTextIdleRelease()
            }
            return@withLock existing
        }
        val file = modelManager.modelFile(spec)
        require(file.exists() && file.length() > 0L) {
            "AI model ${spec.id} is not downloaded"
        }
        val session = withContext(Dispatchers.IO) {
            val opts = OrtSession.SessionOptions().apply {
                val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
                setIntraOpNumThreads(threads)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            try {
                ortEnv.createSession(file.absolutePath, opts)
            } finally {
                opts.close()
            }
        }
        sessions[spec.id] = session
        Log.i(TAG, "Loaded ONNX session ${spec.id} inputs=${session.inputNames} outputs=${session.outputNames}")
        if (spec.id == AiModelCatalog.SIGLIP2_TEXT.id) {
            scheduleTextIdleRelease()
        }
        session
    }

    fun isTextModelWarm(): Boolean = sessions.containsKey(AiModelCatalog.SIGLIP2_TEXT.id)

    fun scheduleTextIdleRelease(delayMs: Long = TEXT_IDLE_TTL_MS) {
        textIdleJob?.cancel()
        textIdleJob = scope.launch {
            delay(delayMs)
            releaseSession(AiModelCatalog.SIGLIP2_TEXT.id)
        }
    }

    suspend fun releaseSession(id: String) = mutex.withLock {
        sessions.remove(id)?.let { s ->
            runCatching { s.close() }
            Log.i(TAG, "Released ONNX session $id")
        }
    }

    suspend fun releaseIndexingSessions() = mutex.withLock {
        val keys = sessions.keys.filter { it != AiModelCatalog.SIGLIP2_TEXT.id }.toList()
        for (k in keys) {
            sessions.remove(k)?.let { runCatching { it.close() } }
        }
        if (keys.isNotEmpty()) {
            Log.i(TAG, "Released indexing ONNX sessions: $keys")
        }
    }

    suspend fun releaseAll() = mutex.withLock {
        textIdleJob?.cancel()
        textIdleJob = null
        sessions.values.forEach { runCatching { it.close() } }
        sessions.clear()
        Log.i(TAG, "Released all ONNX sessions")
    }

    companion object {
        private const val TAG = "AiSessionPool"
        private const val TEXT_IDLE_TTL_MS = 60_000L
    }
}
