package app.fotobunker.upload

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class TusErrorsTest {
    @Test
    fun `the server's error code is kept and a mismatch means the file changed`() {
        val refused = failureFor(422, """{"code":"checksum_mismatch","message":"no match"}""") as UploadRefused

        assertEquals("checksum_mismatch", refused.code)
        assertTrue(refused.isChangedFile)
    }

    @Test
    fun `other refusals are not a changed file`() {
        val refused = failureFor(422, """{"code":"unsupported_file","message":"no"}""") as UploadRefused

        assertFalse(refused.isChangedFile)
    }

    @Test
    fun `a redirect is a setback to try again, a refusal of the file is still final`() {
        listOf(301, 302, 307, 308).forEach { status ->
            val unavailable = failureFor(status, "") as UploadUnavailable
            assertEquals(status, unavailable.status)
        }
        listOf(400, 404, 413, 415, 422).forEach { status ->
            assertTrue("$status", failureFor(status, "") is UploadRefused)
        }
    }

    @Test
    fun `a redirect on create, offset and chunk is reported as a setback`() {
        val server = MockWebServer()
        server.start()
        try {
            val client = TusClient(OkHttpClient.Builder().followRedirects(false).build())
            val url = server.url("/").toString().trimEnd('/')
            val bytes = "0123456789".toByteArray()
            val source =
                object : ByteSource {
                    override val length = bytes.size.toLong()

                    override fun open(offset: Long): InputStream = ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
                }
            val calls: List<suspend () -> Any?> =
                listOf(
                    { client.create(url, 10, emptyMap()) },
                    { client.offset("$url/api/v1/uploads/abc") },
                    { client.patch("$url/api/v1/uploads/abc", 0, source, 10) {} },
                )
            listOf(302, 307).forEach { status ->
                calls.forEach { call ->
                    server.enqueue(MockResponse().setResponseCode(status).setHeader("Location", "$url/signin"))
                    val failure = runCatching { runBlocking { call() } }.exceptionOrNull()
                    assertEquals("$status", status, (failure as? UploadUnavailable)?.status)
                }
            }
        } finally {
            server.shutdown()
        }
    }
}
