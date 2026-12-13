package app.acloudroid.qwq.security

import app.acloudroid.qwq.feature.photos.ai.engine.RefCountedResourcePool
import app.acloudroid.qwq.feature.photos.ai.model.AiModelManager
import app.acloudroid.qwq.util.LogSanitizer
import app.acloudroid.qwq.util.SafeFileName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class P1SecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `LogSanitizer redacts cookies auth headers dsid signed queries and initSession dumps`() {
        val raw = """
            I/ICloudAuth: Go InitSession returned: {"success":true,"dsid":"1234567890"}
            D/Http: Cookie: X-APPLE-WEBAUTH-TOKEN=secret-tok-123; X-APPLE-WEBAUTH-HSA-TRUST=trust-456
            D/Http: Authorization: Bearer super-secret-jwt
            I/Fetch: GET https://cvws.icloud-content.com.cn/B/abc?token=sig123&e=99999&dsid=1234567890&v=1
        """.trimIndent()

        val scrubbed = LogSanitizer.sanitize(raw)
        assertFalse(scrubbed.contains("secret-tok-123"))
        assertFalse(scrubbed.contains("trust-456"))
        assertFalse(scrubbed.contains("super-secret-jwt"))
        assertFalse(scrubbed.contains("1234567890"))
        assertFalse(scrubbed.contains("sig123"))
        assertTrue(scrubbed.contains("[REDACTED]"))
    }

    @Test
    fun `AiModelManager copyWithLimit aborts oversized zip bomb streams immediately`() {
        val payload = ByteArray(128 * 1024) { 0x41 }
        val out = ByteArrayOutputStream()
        val copied = AiModelManager.copyWithLimit(
            input = ByteArrayInputStream(payload),
            output = out,
            maxBytes = 1024L
        )
        assertEquals(-1L, copied)
        assertEquals(0, out.size())

        val okOut = ByteArrayOutputStream()
        val exact = AiModelManager.copyWithLimit(
            input = ByteArrayInputStream(ByteArray(1024) { 0x42 }),
            output = okOut,
            maxBytes = 1024L
        )
        assertEquals(1024L, exact)
        assertEquals(1024, okOut.size())
    }

    @Test
    fun `SafeFileName blocks path traversal and stays within parent directory`() {
        val parent = tempFolder.newFolder("sandbox")
        val attacks = listOf(
            "../../shared_prefs/acloudroid_encrypted_session.xml",
            "..\\..\\evil.txt",
            "a/b/c.jpg",
            "../",
            "..",
            ".",
            "bad\u0000name.jpg"
        )
        val parentCanonical = parent.canonicalPath + File.separator
        for (attack in attacks) {
            val resolved = SafeFileName.resolveChildSafely(parent, attack)
            assertTrue(
                "Escaped parent for $attack -> ${resolved.canonicalPath}",
                resolved.canonicalPath.startsWith(parentCanonical)
            )
            assertFalse(resolved.name.contains(".."))
            assertFalse(resolved.name.contains('/'))
            assertFalse(resolved.name.contains('\\'))
        }
    }

    @Test
    fun `RefCountedResourcePool never closes a resource while in-flight callers hold it`() = runBlocking {
        class FakeSession {
            val closed = AtomicBoolean(false)
            val activeCalls = AtomicInteger(0)
            val useAfterCloseCount = AtomicInteger(0)
        }

        val created = mutableListOf<FakeSession>()
        val pool = RefCountedResourcePool<FakeSession> { it.closed.set(true) }

        val workers = (1..24).map { idx ->
            async(Dispatchers.Default) {
                repeat(15) {
                    pool.withResource(
                        key = "model_a",
                        create = { FakeSession().also { synchronized(created) { created += it } } }
                    ) { s ->
                        if (s.closed.get()) s.useAfterCloseCount.incrementAndGet()
                        s.activeCalls.incrementAndGet()
                        delay(if (idx % 3 == 0) 5L else 2L)
                        if (s.closed.get()) s.useAfterCloseCount.incrementAndGet()
                        s.activeCalls.decrementAndGet()
                    }
                }
            }
        }
        val releaser = async(Dispatchers.Default) {
            repeat(20) {
                delay(4L)
                pool.release("model_a")
            }
        }
        workers.awaitAll()
        releaser.await()
        pool.releaseMatching { true }

        val totalUac = created.sumOf { it.useAfterCloseCount.get() }
        assertEquals(0, totalUac)
        assertTrue(created.all { it.closed.get() && it.activeCalls.get() == 0 })
    }
}
