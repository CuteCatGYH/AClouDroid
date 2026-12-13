package app.acloudroid.qwq.feature.photos.ai.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GemmaBpeTokenizerTest {

    @Test
    fun `protobuf parser and BPE merge respect lowercase spiece eos and fixed 64 pad`() {
        val modelBytes = buildTestSentencePieceModel(
            listOf(
                PieceSpec("<pad>", 0f, 3),
                PieceSpec("<eos>", 0f, 3),
                PieceSpec("<bos>", 0f, 3),
                PieceSpec("<unk>", 0f, 2),
                PieceSpec("<0xE7>", 0f, 6),
                PieceSpec("<0x8C>", 0f, 6),
                PieceSpec("<0xAB>", 0f, 6),
                PieceSpec("a", -1f, 1),
                PieceSpec("\u2581", -2f, 1),
                PieceSpec("c", -3f, 1),
                PieceSpec("t", -4f, 1),
                PieceSpec("ca", -5f, 1),
                PieceSpec("cat", -6f, 1),
                PieceSpec("\u2581ca", -7f, 1),
                PieceSpec("\u2581cat", -2.5f, 1), // higher score = earlier BPE merge
                PieceSpec("猫", -10f, 1),
                PieceSpec("咪", -11f, 1),
                PieceSpec("猫咪", -1.5f, 1)
            )
        )

        val tok = GemmaBpeTokenizer.fromTokenizerModelBytes(modelBytes)
        val encoded = tok.encode("A CAT 猫咪", maxLength = 64)

        assertEquals(64, encoded.size)
        // Expect: ["a", "▁cat", "▁", "猫咪", <eos>, <pad>...]
        assertEquals(7L, encoded[0])
        assertEquals(14L, encoded[1])
        assertEquals(8L, encoded[2])
        assertEquals(17L, encoded[3])
        assertEquals(1L, encoded[4]) // <eos>
        for (i in 5 until 64) {
            assertEquals(0L, encoded[i]) // <pad>
        }
    }

    @Test
    fun `unlisted unicode character falls back cleanly to UTF-8 byte tokens`() {
        val modelBytes = buildTestSentencePieceModel(
            listOf(
                PieceSpec("<pad>", 0f, 3),
                PieceSpec("<eos>", 0f, 3),
                PieceSpec("<bos>", 0f, 3),
                PieceSpec("<unk>", 0f, 2),
                PieceSpec("<0xE7>", 0f, 6),
                PieceSpec("<0x8C>", 0f, 6),
                PieceSpec("<0xAB>", 0f, 6)
            )
        )
        val tok = GemmaBpeTokenizer.fromTokenizerModelBytes(modelBytes)
        val encoded = tok.encode("猫") // UTF-8: E7 8C AB
        assertEquals(4L, encoded[0])
        assertEquals(5L, encoded[1])
        assertEquals(6L, encoded[2])
        assertEquals(1L, encoded[3])
        assertTrue(encoded.drop(4).all { it == 0L })
    }

    private data class PieceSpec(val text: String, val score: Float, val type: Int)

    private fun buildTestSentencePieceModel(pieces: List<PieceSpec>): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in pieces) {
            val pieceOut = ByteArrayOutputStream()
            val textBytes = p.text.toByteArray(Charsets.UTF_8)
            writeVarint(pieceOut, (1 shl 3) or 2)
            writeVarint(pieceOut, textBytes.size)
            pieceOut.write(textBytes)

            writeVarint(pieceOut, (2 shl 3) or 5)
            pieceOut.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(p.score).array())

            writeVarint(pieceOut, (3 shl 3) or 0)
            writeVarint(pieceOut, p.type)

            val inner = pieceOut.toByteArray()
            writeVarint(out, (1 shl 3) or 2)
            writeVarint(out, inner.size)
            out.write(inner)
        }
        return out.toByteArray()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (true) {
            if ((v and 0x7F.inv()) == 0) {
                out.write(v)
                return
            }
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
    }
}
