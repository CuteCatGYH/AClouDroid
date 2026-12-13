package app.acloudroid.qwq.feature.photos.ai.engine

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Pure-Kotlin SentencePiece BPE tokenizer compatible with Gemma / `siglip2-base-patch16-224`.
 *
 * Parses the ~4.2 MB `tokenizer.model` Protobuf directly without extra `.so` JNI binaries or the
 * 34 MB `tokenizer.json`. Enforces SigLIP 2's required preprocessing contract:
 *  - Lowercase normalization + space-to-`▁` (`\u2581`) replacement
 *  - Greedy highest-score BPE merging with UTF-8 `<0xXX>` byte fallback
 *  - Trailing `<eos>` (`id=1`) and fixed-length right `<pad>` (`id=0`) to `maxLength = 64`
 */
class GemmaBpeTokenizer(
    private val tokenToId: Map<String, Int>,
    private val tokenScoreByText: Map<String, Float>,
    private val byteFallbackIds: IntArray,
    val padId: Int = DEFAULT_PAD_ID,
    val eosId: Int = DEFAULT_EOS_ID,
    val unkId: Int = DEFAULT_UNK_ID
) {
    fun encode(rawQuery: String, maxLength: Int = DEFAULT_MAX_LENGTH): LongArray {
        val normalized = rawQuery.trim().lowercase(Locale.ROOT).replace(' ', SPIECE_UNDERLINE)
        val ids = LongArray(maxLength) { padId.toLong() }
        if (normalized.isEmpty()) {
            ids[0] = eosId.toLong()
            return ids
        }

        val tokens = tokenizeBpe(normalized)
        val maxContent = (maxLength - 1).coerceAtLeast(0)
        val contentCount = minOf(tokens.size, maxContent)
        for (i in 0 until contentCount) {
            ids[i] = tokens[i].toLong()
        }
        if (contentCount < maxLength) {
            ids[contentCount] = eosId.toLong()
        }
        return ids
    }

    internal fun tokenizeBpe(normalizedText: String): IntArray {
        if (normalizedText.isEmpty()) return IntArray(0)

        val symbols = ArrayList<String>(normalizedText.length * 2)
        var i = 0
        while (i < normalizedText.length) {
            val cp = normalizedText.codePointAt(i)
            val charLen = Character.charCount(cp)
            val piece = normalizedText.substring(i, i + charLen)
            if (tokenToId.containsKey(piece)) {
                symbols.add(piece)
            } else {
                val utf8 = piece.toByteArray(Charsets.UTF_8)
                for (b in utf8) {
                    val idx = b.toInt() and 0xFF
                    symbols.add(bytePieceName(idx))
                }
            }
            i += charLen
        }

        // Greedy SentencePiece BPE: merge adjacent pair producing highest vocab score.
        while (symbols.size >= 2) {
            var bestPos = -1
            var bestScore = Float.NEGATIVE_INFINITY
            var bestMerged = ""
            for (idx in 0 until symbols.size - 1) {
                val candidate = symbols[idx] + symbols[idx + 1]
                val score = tokenScoreByText[candidate]
                if (score != null && score > bestScore) {
                    bestScore = score
                    bestPos = idx
                    bestMerged = candidate
                }
            }
            if (bestPos < 0) break
            symbols[bestPos] = bestMerged
            symbols.removeAt(bestPos + 1)
        }

        val out = IntArray(symbols.size)
        for (idx in symbols.indices) {
            val sym = symbols[idx]
            val id = tokenToId[sym]
            if (id != null) {
                out[idx] = id
            } else if (sym.startsWith("<0x") && sym.endsWith(">") && sym.length == 6) {
                val bVal = sym.substring(3, 5).toIntOrNull(16)
                out[idx] = if (bVal != null && bVal in 0..255 && byteFallbackIds[bVal] >= 0) {
                    byteFallbackIds[bVal]
                } else {
                    unkId
                }
            } else {
                out[idx] = unkId
            }
        }
        return out
    }

    companion object {
        const val DEFAULT_MAX_LENGTH = 64
        const val DEFAULT_PAD_ID = 0
        const val DEFAULT_EOS_ID = 1
        const val DEFAULT_UNK_ID = 3
        private const val SPIECE_UNDERLINE = '\u2581'
        private const val PIECE_TYPE_NORMAL = 1
        private const val PIECE_TYPE_BYTE = 6

        fun fromTokenizerModelFile(file: File): GemmaBpeTokenizer =
            fromTokenizerModelBytes(file.readBytes())

        fun fromTokenizerModelBytes(bytes: ByteArray): GemmaBpeTokenizer {
            val tokenToId = HashMap<String, Int>(262144)
            val mergeScores = HashMap<String, Float>(262144)
            val byteFallbackIds = IntArray(256) { -1 }

            var padId = DEFAULT_PAD_ID
            var eosId = DEFAULT_EOS_ID
            var unkId = DEFAULT_UNK_ID

            var pos = 0
            var pieceIdx = 0
            while (pos < bytes.size) {
                val (tag, nextPos) = readVarint(bytes, pos)
                pos = nextPos
                val fieldNo = (tag ushr 3).toInt()
                val wireType = (tag and 7L).toInt()
                when (wireType) {
                    0 -> {
                        val (_, p2) = readVarint(bytes, pos)
                        pos = p2
                    }
                    1 -> pos += 8
                    5 -> pos += 4
                    2 -> {
                        val (len, p2) = readVarint(bytes, pos)
                        val end = p2 + len.toInt()
                        if (fieldNo == 1) {
                            parseSentencePiece(bytes, p2, end) { text, score, type ->
                                val id = pieceIdx++
                                tokenToId[text] = id
                                when (text) {
                                    "<pad>" -> padId = id
                                    "<eos>" -> eosId = id
                                    "<unk>" -> unkId = id
                                }
                                if (type == PIECE_TYPE_BYTE && text.startsWith("<0x") && text.endsWith(">") && text.length == 6) {
                                    val bVal = text.substring(3, 5).toIntOrNull(16)
                                    if (bVal != null && bVal in 0..255) {
                                        byteFallbackIds[bVal] = id
                                    }
                                }
                                if (type == PIECE_TYPE_NORMAL) {
                                    mergeScores[text] = score
                                }
                            }
                        } else if (fieldNo == 2) {
                            parseTrainerSpecIds(bytes, p2, end) { specUnk, specEos, specPad ->
                                if (specUnk >= 0) unkId = specUnk
                                if (specEos >= 0) eosId = specEos
                                if (specPad >= 0) padId = specPad
                            }
                        }
                        pos = end
                    }
                    else -> break
                }
            }

            return GemmaBpeTokenizer(
                tokenToId = tokenToId,
                tokenScoreByText = mergeScores,
                byteFallbackIds = byteFallbackIds,
                padId = padId,
                eosId = eosId,
                unkId = unkId
            )
        }

        private inline fun parseSentencePiece(
            buf: ByteArray,
            start: Int,
            end: Int,
            onParsed: (text: String, score: Float, type: Int) -> Unit
        ) {
            var text = ""
            var score = 0f
            var type = PIECE_TYPE_NORMAL
            var pos = start
            while (pos < end) {
                val (tag, p2) = readVarint(buf, pos)
                pos = p2
                val fn = (tag ushr 3).toInt()
                val wt = (tag and 7L).toInt()
                when (wt) {
                    0 -> {
                        val (v, p3) = readVarint(buf, pos)
                        pos = p3
                        if (fn == 3) type = v.toInt()
                    }
                    1 -> pos += 8
                    5 -> {
                        if (fn == 2 && pos + 4 <= end) {
                            score = ByteBuffer.wrap(buf, pos, 4).order(ByteOrder.LITTLE_ENDIAN).float
                        }
                        pos += 4
                    }
                    2 -> {
                        val (len, p3) = readVarint(buf, pos)
                        val sEnd = (p3 + len.toInt()).coerceAtMost(end)
                        if (fn == 1) {
                            text = String(buf, p3, sEnd - p3, Charsets.UTF_8)
                        }
                        pos = sEnd
                    }
                    else -> break
                }
            }
            onParsed(text, score, type)
        }

        private inline fun parseTrainerSpecIds(
            buf: ByteArray,
            start: Int,
            end: Int,
            onIds: (unkId: Int, eosId: Int, padId: Int) -> Unit
        ) {
            var unk = -1
            var eos = -1
            var pad = -1
            var pos = start
            while (pos < end) {
                val (tag, p2) = readVarint(buf, pos)
                pos = p2
                val fn = (tag ushr 3).toInt()
                val wt = (tag and 7L).toInt()
                when (wt) {
                    0 -> {
                        val (v, p3) = readVarint(buf, pos)
                        pos = p3
                        when (fn) {
                            40 -> unk = v.toInt()
                            42 -> eos = v.toInt()
                            43 -> pad = v.toInt()
                        }
                    }
                    1 -> pos += 8
                    5 -> pos += 4
                    2 -> {
                        val (len, p3) = readVarint(buf, pos)
                        pos = (p3 + len.toInt()).coerceAtMost(end)
                    }
                    else -> break
                }
            }
            onIds(unk, eos, pad)
        }

        private fun readVarint(buf: ByteArray, offset: Int): Pair<Long, Int> {
            var i = offset
            var shift = 0
            var result = 0L
            while (i < buf.size) {
                val b = buf[i++].toLong() and 0xFFL
                result = result or ((b and 0x7FL) shl shift)
                if ((b and 0x80L) == 0L) break
                shift += 7
            }
            return result to i
        }

        private fun bytePieceName(byteVal: Int): String =
            "<0x%02X>".format(Locale.ROOT, byteVal and 0xFF)
    }
}
