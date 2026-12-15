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
import java.io.File

/**
 * Pure-JVM reference-counted resource pool that guarantees a borrowed resource is never closed
 * while any caller is still executing inside [withResource].
 */
internal class RefCountedResourcePool<V : Any>(
    private val closeResource: (V) -> Unit
) {
    private class Entry<V : Any>(
        val value: V,
        var inFlight: Int = 0,
        var pendingClose: Boolean = false
    )

    private val mutex = Mutex()
    private val entries = mutableMapOf<String, Entry<V>>()

    suspend fun <T> withResource(
        key: String,
        create: suspend () -> V,
        onAcquired: () -> Unit = {},
        block: suspend (V) -> T
    ): T {
        val entry = mutex.withLock {
            val existing = entries[key]
            val target = if (existing != null && !existing.pendingClose) {
                existing
            } else {
                val created = Entry(create())
                entries[key] = created
                created
            }
            target.inFlight++
            onAcquired()
            target
        }

        return try {
            block(entry.value)
        } finally {
            var toClose: V? = null
            mutex.withLock {
                entry.inFlight--
                if (entry.inFlight <= 0 && entry.pendingClose) {
                    toClose = entry.value
                }
            }
            toClose?.let { closeResource(it) }
        }
    }

    fun contains(key: String): Boolean = entries.containsKey(key)

    suspend fun release(key: String): Boolean {
        var toClose: V? = null
        var removed = false
        mutex.withLock {
            val entry = entries.remove(key) ?: return@withLock
            removed = true
            if (entry.inFlight <= 0) {
                toClose = entry.value
            } else {
                entry.pendingClose = true
            }
        }
        toClose?.let { closeResource(it) }
        return removed
    }

    suspend fun releaseMatching(predicate: (String) -> Boolean): List<String> {
        val toClose = mutableListOf<V>()
        val removedKeys = mutableListOf<String>()
        mutex.withLock {
            val keys = entries.keys.filter(predicate).toList()
            for (k in keys) {
                val entry = entries.remove(k) ?: continue
                removedKeys += k
                if (entry.inFlight <= 0) {
                    toClose += entry.value
                } else {
                    entry.pendingClose = true
                }
            }
        }
        toClose.forEach { closeResource(it) }
        return removedKeys
    }
}

/**
 * Thread-safe manager of ONNX Runtime sessions with strict separation between background
 * indexing models and the large foreground [AiModelCatalog.SIGLIP2_TEXT] (~283 MB) encoder.
 *
 * Uses scoped borrowing ([withSession]) with per-session reference counting so idle/cleanup
 * releases never close an [OrtSession] while an inference call is in flight.
 */
class AiSessionPool(
    private val modelManager: AiModelManager
) {
    private val ortEnv: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val pool = RefCountedResourcePool<OrtSession> { session ->
        runCatching { session.close() }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var textIdleJob: Job? = null

    fun env(): OrtEnvironment = ortEnv

    suspend fun <T> withSession(
        spec: AiModelFileSpec,
        block: suspend (OrtSession) -> T
    ): T {
        return pool.withResource(
            key = spec.id,
            create = {
                val file = modelManager.modelFile(spec)
                require(file.exists() && file.length() > 0L) {
                    "AI model ${spec.id} is not downloaded"
                }
                val session = withContext(Dispatchers.IO) {
                    createCpuSession(file)
                }
                Log.i(
                    TAG,
                    "Loaded ONNX session ${spec.id} backend=CPU inputs=${session.inputNames} outputs=${session.outputNames}"
                )
                session
            },
            onAcquired = {
                if (spec.id == AiModelCatalog.SIGLIP2_TEXT.id) {
                    scheduleTextIdleRelease()
                }
            },
            block = block
        )
    }

    fun isTextModelWarm(): Boolean = pool.contains(AiModelCatalog.SIGLIP2_TEXT.id)

    fun scheduleTextIdleRelease(delayMs: Long = TEXT_IDLE_TTL_MS) {
        textIdleJob?.cancel()
        textIdleJob = scope.launch {
            delay(delayMs)
            releaseSession(AiModelCatalog.SIGLIP2_TEXT.id)
        }
    }

    suspend fun releaseSession(id: String) {
        if (pool.release(id)) {
            Log.i(TAG, "Released ONNX session $id")
        }
    }

    suspend fun releaseIndexingSessions() {
        val keys = pool.releaseMatching { it != AiModelCatalog.SIGLIP2_TEXT.id }
        if (keys.isNotEmpty()) {
            Log.i(TAG, "Released indexing ONNX sessions: $keys")
        }
    }

    suspend fun releaseAll() {
        textIdleJob?.cancel()
        textIdleJob = null
        pool.releaseMatching { true }
        Log.i(TAG, "Released all ONNX sessions")
    }

    private fun createCpuSession(file: File): OrtSession {
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // Disable busy-wait spinning so background indexing stays cooler and leaves headroom for UI.
            runCatching { addConfigEntry("session.intra_op.allow_spinning", "0") }
        }
        return try {
            ortEnv.createSession(file.absolutePath, opts)
        } finally {
            opts.close()
        }
    }

    companion object {
        private const val TAG = "AiSessionPool"
        private const val TEXT_IDLE_TTL_MS = 60_000L
    }
}
