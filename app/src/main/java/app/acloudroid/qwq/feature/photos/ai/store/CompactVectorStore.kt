package app.acloudroid.qwq.feature.photos.ai.store

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

data class SemanticSearchHit(
    val slot: Int,
    val score: Float
)

data class SemanticSearchResponse(
    val hits: List<SemanticSearchHit>,
    val validSlots: Int,
    val medianScore: Float,
    val lowerSigma: Float,
    val effectiveMinScore: Float
)

/**
 * Compact binary flat-file store (`siglip_v1.vec`) for 768-dim INT8-quantized L2-normalized vectors.
 *
 * Record layout (fixed 772 bytes per slot after 16-byte header):
 *  - [0..3]   float32 scale (`maxAbs / 127f`)
 *  - [4..771] int8[768] quantized embedding
 *
 * At 18,000 photos the entire corpus occupies ~13.9 MB on disk and in RAM, avoiding SQLite cursor
 * allocation overhead and enabling fast exact 4x-unrolled brute-force cosine similarity scans.
 */
class CompactVectorStore(
    private val file: File,
    val dim: Int = DEFAULT_DIM
) {
    private val recordBytes: Int = 4 + dim
    private val ioMutex = Mutex()

    @Volatile
    private var cachedSlotCount: Int = 0

    @Volatile
    private var cachedScales: FloatArray = FloatArray(0)

    @Volatile
    private var cachedQuantized: ByteArray = ByteArray(0)

    suspend fun putVector(slot: Int, normalizedVector: FloatArray) = withContext(Dispatchers.IO) {
        require(slot >= 0) { "Negative slot: $slot" }
        require(normalizedVector.size == dim) { "Expected dim=$dim, got ${normalizedVector.size}" }
        val (quant, scale) = quantizeNormalized(normalizedVector)

        ioMutex.withLock {
            file.parentFile?.mkdirs()
            RandomAccessFile(file, "rw").use { raf ->
                val curSlots = readOrInitHeader(raf)
                val newSlots = maxOf(curSlots, slot + 1)
                val neededLen = HEADER_BYTES.toLong() + newSlots.toLong() * recordBytes
                if (raf.length() < neededLen) {
                    raf.setLength(neededLen)
                }
                val buf = ByteBuffer.allocate(recordBytes).order(ByteOrder.LITTLE_ENDIAN)
                buf.putFloat(scale)
                buf.put(quant)
                raf.seek(HEADER_BYTES.toLong() + slot.toLong() * recordBytes)
                raf.write(buf.array())
                if (newSlots != curSlots) {
                    raf.seek(8L)
                    val hdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                    hdr.putInt(newSlots)
                    hdr.putInt(dim)
                    raf.write(hdr.array())
                }
            }
            // Keep in-memory index fresh if already loaded.
            if (cachedSlotCount > 0) {
                loadIntoMemoryLocked()
            }
        }
    }

    suspend fun searchTopK(
        queryNormalized: FloatArray,
        minScore: Float = 0.14f,
        topK: Int = 200
    ): List<SemanticSearchHit> = withContext(Dispatchers.Default) {
        require(queryNormalized.size == dim) { "Expected dim=$dim, got ${queryNormalized.size}" }
        ensureLoaded()
        val count = cachedSlotCount
        val scales = cachedScales
        val quant = cachedQuantized
        if (count <= 0 || scales.size < count || quant.size < count * dim) {
            return@withContext emptyList()
        }
        scoreTopK(queryNormalized, dim, count, scales, quant, minScore, topK)
    }

    suspend fun searchAdaptiveTopK(
        queryNormalized: FloatArray,
        minScore: Float = DEFAULT_ADAPTIVE_MIN_SCORE,
        minZScore: Float = DEFAULT_ADAPTIVE_Z_SCORE,
        certainScore: Float = DEFAULT_CERTAIN_SCORE,
        maxDropFromTop: Float = DEFAULT_MAX_DROP_FROM_TOP,
        minSlotsForAdaptive: Int = DEFAULT_MIN_SLOTS_FOR_ADAPTIVE,
        topK: Int = 180
    ): SemanticSearchResponse = withContext(Dispatchers.Default) {
        require(queryNormalized.size == dim) { "Expected dim=$dim, got ${queryNormalized.size}" }
        ensureLoaded()
        val count = cachedSlotCount
        val scales = cachedScales
        val quant = cachedQuantized
        if (count <= 0 || scales.size < count || quant.size < count * dim) {
            return@withContext SemanticSearchResponse(
                hits = emptyList(),
                validSlots = 0,
                medianScore = 0f,
                lowerSigma = 0f,
                effectiveMinScore = minScore
            )
        }
        scoreAdaptiveTopK(
            queryNormalized = queryNormalized,
            dim = dim,
            slotCount = count,
            scales = scales,
            quantized = quant,
            minScore = minScore,
            minZScore = minZScore,
            certainScore = certainScore,
            maxDropFromTop = maxDropFromTop,
            minSlotsForAdaptive = minSlotsForAdaptive,
            topK = topK
        )
    }

    suspend fun ensureLoaded() = withContext(Dispatchers.IO) {
        if (cachedSlotCount > 0) return@withContext
        ioMutex.withLock {
            if (cachedSlotCount == 0) {
                loadIntoMemoryLocked()
            }
        }
    }

    suspend fun releaseMemory() = ioMutex.withLock {
        cachedSlotCount = 0
        cachedScales = FloatArray(0)
        cachedQuantized = ByteArray(0)
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            cachedSlotCount = 0
            cachedScales = FloatArray(0)
            cachedQuantized = ByteArray(0)
            if (file.exists()) {
                file.delete()
            }
        }
    }

    fun loadedSlotCount(): Int = cachedSlotCount

    private fun readOrInitHeader(raf: RandomAccessFile): Int {
        if (raf.length() < HEADER_BYTES) {
            val hdr = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            hdr.putInt(MAGIC)
            hdr.putInt(FORMAT_VERSION)
            hdr.putInt(0)
            hdr.putInt(dim)
            raf.seek(0L)
            raf.write(hdr.array())
            return 0
        }
        val hdrBytes = ByteArray(HEADER_BYTES)
        raf.seek(0L)
        raf.readFully(hdrBytes)
        val hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = hdr.getInt()
        val ver = hdr.getInt()
        val slots = hdr.getInt()
        val fileDim = hdr.getInt()
        if (magic != MAGIC || ver != FORMAT_VERSION || fileDim != dim) {
            // Incompatible file: reset cleanly
            val fresh = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            fresh.putInt(MAGIC)
            fresh.putInt(FORMAT_VERSION)
            fresh.putInt(0)
            fresh.putInt(dim)
            raf.setLength(HEADER_BYTES.toLong())
            raf.seek(0L)
            raf.write(fresh.array())
            return 0
        }
        return slots
    }

    private fun loadIntoMemoryLocked() {
        if (!file.exists() || file.length() < HEADER_BYTES) {
            cachedSlotCount = 0
            cachedScales = FloatArray(0)
            cachedQuantized = ByteArray(0)
            return
        }
        RandomAccessFile(file, "r").use { raf ->
            val hdrBytes = ByteArray(HEADER_BYTES)
            raf.seek(0L)
            raf.readFully(hdrBytes)
            val hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = hdr.getInt()
            val ver = hdr.getInt()
            val slots = hdr.getInt()
            val fileDim = hdr.getInt()
            if (magic != MAGIC || ver != FORMAT_VERSION || fileDim != dim || slots <= 0) {
                cachedSlotCount = 0
                cachedScales = FloatArray(0)
                cachedQuantized = ByteArray(0)
                return
            }
            val expectedBytes = HEADER_BYTES.toLong() + slots.toLong() * recordBytes
            val availableSlots = if (raf.length() >= expectedBytes) {
                slots
            } else {
                ((raf.length() - HEADER_BYTES) / recordBytes).toInt().coerceAtLeast(0)
            }
            val scales = FloatArray(availableSlots)
            val quant = ByteArray(availableSlots * dim)
            val rowBuf = ByteArray(recordBytes)
            val scaleWrap = ByteBuffer.wrap(rowBuf, 0, 4).order(ByteOrder.LITTLE_ENDIAN)
            raf.seek(HEADER_BYTES.toLong())
            for (s in 0 until availableSlots) {
                raf.readFully(rowBuf)
                scaleWrap.rewind()
                scales[s] = scaleWrap.getFloat()
                System.arraycopy(rowBuf, 4, quant, s * dim, dim)
            }
            cachedScales = scales
            cachedQuantized = quant
            cachedSlotCount = availableSlots
        }
    }

    companion object {
        const val DEFAULT_DIM = 768
        private const val HEADER_BYTES = 16
        private const val MAGIC = 0x41434C56 // 'ACLV'
        private const val FORMAT_VERSION = 1

        fun l2Normalize(vec: FloatArray): FloatArray {
            var sumSq = 0.0
            for (v in vec) sumSq += (v * v).toDouble()
            if (sumSq <= 1e-12) return vec.copyOf()
            val inv = (1.0 / sqrt(sumSq)).toFloat()
            return FloatArray(vec.size) { i -> vec[i] * inv }
        }

        fun quantizeNormalized(vec: FloatArray): Pair<ByteArray, Float> {
            var maxAbs = 0f
            for (v in vec) {
                val a = abs(v)
                if (a > maxAbs) maxAbs = a
            }
            val scale = if (maxAbs > 1e-8f) maxAbs / 127f else 1f
            val invScale = 1f / scale
            val out = ByteArray(vec.size)
            for (i in vec.indices) {
                val q = (vec[i] * invScale).let {
                    if (it >= 0f) (it + 0.5f).toInt() else (it - 0.5f).toInt()
                }.coerceIn(-127, 127)
                out[i] = q.toByte()
            }
            return out to scale
        }

        internal fun scoreTopK(
            queryNormalized: FloatArray,
            dim: Int,
            slotCount: Int,
            scales: FloatArray,
            quantized: ByteArray,
            minScore: Float,
            topK: Int
        ): List<SemanticSearchHit> {
            if (slotCount <= 0 || topK <= 0) return emptyList()
            val q = l2Normalize(queryNormalized)
            // Maintain bounded min-heap of size <= topK
            val heap = java.util.PriorityQueue<SemanticSearchHit>(minOf(topK + 1, 256)) { a, b ->
                a.score.compareTo(b.score)
            }
            val unrollLimit = dim - (dim % 4)
            for (s in 0 until slotCount) {
                val scale = scales[s]
                if (scale <= 0f) continue
                val base = s * dim
                var dot0 = 0f
                var dot1 = 0f
                var dot2 = 0f
                var dot3 = 0f
                var i = 0
                while (i < unrollLimit) {
                    dot0 += q[i] * quantized[base + i].toInt()
                    dot1 += q[i + 1] * quantized[base + i + 1].toInt()
                    dot2 += q[i + 2] * quantized[base + i + 2].toInt()
                    dot3 += q[i + 3] * quantized[base + i + 3].toInt()
                    i += 4
                }
                var sum = dot0 + dot1 + dot2 + dot3
                while (i < dim) {
                    sum += q[i] * quantized[base + i].toInt()
                    i++
                }
                val score = sum * scale
                if (score >= minScore) {
                    if (heap.size < topK) {
                        heap.offer(SemanticSearchHit(s, score))
                    } else if (score > (heap.peek()?.score ?: Float.NEGATIVE_INFINITY)) {
                        heap.poll()
                        heap.offer(SemanticSearchHit(s, score))
                    }
                }
            }
            return heap.sortedByDescending { it.score }
        }

        /**
         * Single-pass SigLIP 2 cosine search with gallery-adaptive background suppression.
         *
         * Different queries exhibit different mean cosine baselines ("hubness"): e.g. an abstract
         * word or brand name can shift the whole gallery upward by +0.03 while a concrete object
         * sits lower. Using a fixed 320-bin histogram (`[-0.25, +0.55]`, step 0.0025), we estimate
         * the uncontaminated lower-tail background distribution via `median (p50)` and
         * `lowerSigma = max(p50 - p16, 0.008)` — unaffected even when 15–20% of the library are
         * true matches (e.g. a user's pet) — and filter hits by:
         * `max(minScore, min(p50 + minZScore * lowerSigma, certainScore), topScore - maxDropFromTop)`.
         */
        internal fun scoreAdaptiveTopK(
            queryNormalized: FloatArray,
            dim: Int,
            slotCount: Int,
            scales: FloatArray,
            quantized: ByteArray,
            minScore: Float = DEFAULT_ADAPTIVE_MIN_SCORE,
            minZScore: Float = DEFAULT_ADAPTIVE_Z_SCORE,
            certainScore: Float = DEFAULT_CERTAIN_SCORE,
            maxDropFromTop: Float = DEFAULT_MAX_DROP_FROM_TOP,
            minSlotsForAdaptive: Int = DEFAULT_MIN_SLOTS_FOR_ADAPTIVE,
            topK: Int = 180
        ): SemanticSearchResponse {
            if (slotCount <= 0 || topK <= 0) {
                return SemanticSearchResponse(emptyList(), 0, 0f, 0f, minScore)
            }
            val q = l2Normalize(queryNormalized)
            val heap = java.util.PriorityQueue<SemanticSearchHit>(minOf(topK + 1, 256)) { a, b ->
                a.score.compareTo(b.score)
            }
            val hist = IntArray(HIST_BINS)
            var validSlots = 0
            val unrollLimit = dim - (dim % 4)
            for (s in 0 until slotCount) {
                val scale = scales[s]
                if (scale <= 0f) continue
                val base = s * dim
                var dot0 = 0f
                var dot1 = 0f
                var dot2 = 0f
                var dot3 = 0f
                var i = 0
                while (i < unrollLimit) {
                    dot0 += q[i] * quantized[base + i].toInt()
                    dot1 += q[i + 1] * quantized[base + i + 1].toInt()
                    dot2 += q[i + 2] * quantized[base + i + 2].toInt()
                    dot3 += q[i + 3] * quantized[base + i + 3].toInt()
                    i += 4
                }
                var sum = dot0 + dot1 + dot2 + dot3
                while (i < dim) {
                    sum += q[i] * quantized[base + i].toInt()
                    i++
                }
                val score = sum * scale
                validSlots++
                val bin = ((score - HIST_MIN) * HIST_INV_STEP).toInt().coerceIn(0, HIST_BINS - 1)
                hist[bin]++
                if (score >= minScore) {
                    if (heap.size < topK) {
                        heap.offer(SemanticSearchHit(s, score))
                    } else if (score > (heap.peek()?.score ?: Float.NEGATIVE_INFINITY)) {
                        heap.poll()
                        heap.offer(SemanticSearchHit(s, score))
                    }
                }
            }
            if (validSlots == 0) {
                return SemanticSearchResponse(emptyList(), 0, 0f, 0f, minScore)
            }
            val p50 = histogramPercentile(hist, validSlots, 0.50f)
            val p16 = histogramPercentile(hist, validSlots, 0.1587f)
            val lowerSigma = maxOf(p50 - p16, MIN_ADAPTIVE_SIGMA)
            val baseFloor = if (validSlots >= minSlotsForAdaptive && minZScore > 0f) {
                val adaptiveFloor = minOf(p50 + minZScore * lowerSigma, certainScore)
                maxOf(minScore, adaptiveFloor)
            } else {
                minScore
            }
            val sorted = heap.sortedByDescending { it.score }
            val topScore = sorted.firstOrNull()?.score
            val effectiveFloor = if (topScore != null && maxDropFromTop > 0f) {
                maxOf(baseFloor, topScore - maxDropFromTop)
            } else {
                baseFloor
            }
            val filtered = sorted.filter { it.score >= effectiveFloor }
            return SemanticSearchResponse(
                hits = filtered,
                validSlots = validSlots,
                medianScore = p50,
                lowerSigma = lowerSigma,
                effectiveMinScore = effectiveFloor
            )
        }

        private fun histogramPercentile(hist: IntArray, total: Int, fraction: Float): Float {
            if (total <= 0) return 0f
            val target = (total * fraction).toInt().coerceIn(0, total - 1)
            var acc = 0
            for (b in 0 until hist.size) {
                val c = hist[b]
                if (c <= 0) continue
                if (acc + c > target) {
                    val within = (target - acc + 0.5f) / c
                    return HIST_MIN + (b + within) * HIST_STEP
                }
                acc += c
            }
            return HIST_MAX
        }

        const val DEFAULT_ADAPTIVE_MIN_SCORE = 0.096f
        const val DEFAULT_ADAPTIVE_Z_SCORE = 2.75f
        const val DEFAULT_CERTAIN_SCORE = 0.165f
        const val DEFAULT_MAX_DROP_FROM_TOP = 0.045f
        const val DEFAULT_MIN_SLOTS_FOR_ADAPTIVE = 32
        private const val MIN_ADAPTIVE_SIGMA = 0.008f
        private const val HIST_MIN = -0.25f
        private const val HIST_MAX = 0.55f
        private const val HIST_BINS = 320
        private const val HIST_STEP = (HIST_MAX - HIST_MIN) / HIST_BINS
        private const val HIST_INV_STEP = 1f / HIST_STEP
    }
}
