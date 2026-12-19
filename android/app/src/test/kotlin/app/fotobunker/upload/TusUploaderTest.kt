package app.fotobunker.upload

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Base64

class TusUploaderTest {
    private val server = MockWebServer()
    private val bytes = "0123456789".toByteArray()
    private val source =
        object : ByteSource {
            override val length = bytes.size.toLong()

            override fun open(offset: Long): InputStream = ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
        }
    private var existing: String? = null
    private val lookedUp = mutableListOf<String>()
    private val savedUrls = mutableListOf<String>()
    private val progress = mutableListOf<Long>()
    private val confirmed = mutableListOf<Long>()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    private fun uploader(chunkBytes: Int = 4) =
        TusUploader(
            client = TusClient(OkHttpClient()),
            lookup = { sha256 ->
                lookedUp += sha256
                existing
            },
            chunkBytes = chunkBytes,
        )

    private fun request() =
        UploadRequest(
            serverUrl = server.url("/").toString().trimEnd('/'),
            sha256 = "ab".repeat(32),
            metadata = mapOf("sha256" to "ab".repeat(32), "kind" to "photo", "taken_at" to "2026-12-12T14:10:00Z"),
        )

    private fun url(id: String) = server.url("/api/v1/uploads/$id").toString()

    private suspend fun run(
        saved: String? = null,
        chunkBytes: Int = 4,
    ) = uploader(chunkBytes).upload(request(), source, saved, { savedUrls += it }, { progress += it }, { confirmed += it })

    private fun offsetReply(offset: Int) =
        MockResponse().setResponseCode(200).addHeader("Upload-Offset", offset).addHeader("Upload-Length", 10)

    private fun chunkReply(
        offset: Int,
        mediaId: String? = null,
    ) = MockResponse().setResponseCode(204).addHeader("Upload-Offset", offset).apply { if (mediaId != null) addHeader("Media-Id", mediaId) }

    @Test
    fun `a new upload creates the upload with its metadata and sends the file in chunks`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(201).addHeader("Location", "http://localhost:1/api/v1/uploads/$ID"))
            server.enqueue(chunkReply(4))
            server.enqueue(chunkReply(8))
            server.enqueue(chunkReply(10, mediaId = "m1"))

            val result = run()

            assertEquals(UploadResult.Stored("m1"), result)
            val create = server.takeRequest()
            assertEquals("POST", create.method)
            assertEquals("/api/v1/uploads", create.path)
            assertEquals("10", create.getHeader("Upload-Length"))
            assertEquals("1.0.0", create.getHeader("Tus-Resumable"))
            val kind =
                create
                    .let { checkNotNull(it.getHeader("Upload-Metadata")) }
                    .split(",")
                    .first { it.startsWith("kind ") }
                    .removePrefix("kind ")
            assertEquals("photo", String(Base64.getDecoder().decode(kind)))
            // The address in Location is rebuilt on the server the person signed in to.
            assertEquals(listOf("/api/v1/uploads/$ID"), savedUrls.map { it.substringAfter(server.port.toString()) })
            val patches = List(3) { server.takeRequest() }
            assertEquals(listOf("/api/v1/uploads/$ID"), patches.map { it.path }.distinct())
            assertEquals(listOf("0", "4", "8"), patches.map { it.getHeader("Upload-Offset") })
            assertEquals(listOf("0123", "4567", "89"), patches.map { it.body.readUtf8() })
            assertEquals("application/offset+octet-stream", patches[0].getHeader("Content-Type"))
            assertEquals(10L, progress.last())
            assertEquals(listOf(0L, 4L, 8L, 10L), confirmed)
        }

    @Test
    fun `an upload that was started resumes from the offset the server reports`() =
        runTest {
            server.enqueue(offsetReply(4))
            server.enqueue(chunkReply(8))
            server.enqueue(chunkReply(10, mediaId = "m1"))

            val result = run(saved = url(ID))

            assertEquals(UploadResult.Stored("m1"), result)
            assertEquals(listOf("HEAD", "PATCH", "PATCH"), List(3) { server.takeRequest() }.map { it.method })
            assertEquals(3, server.requestCount)
            assertTrue(savedUrls.isEmpty())
            assertEquals(listOf(4L, 8L, 10L), confirmed)
        }

    @Test
    fun `a request that does not match the server offset asks again and resumes`() =
        runTest {
            server.enqueue(offsetReply(0))
            server.enqueue(MockResponse().setResponseCode(409).setBody("""{"code":"conflict","message":"offset"}"""))
            server.enqueue(offsetReply(6))
            server.enqueue(chunkReply(10, mediaId = "m2"))

            val result = run(saved = url(ID), chunkBytes = 6)

            assertEquals(UploadResult.Stored("m2"), result)
            val requests = List(4) { server.takeRequest() }
            assertEquals(listOf("HEAD", "PATCH", "HEAD", "PATCH"), requests.map { it.method })
            assertEquals("6", requests[3].getHeader("Upload-Offset"))
            assertEquals("6789", requests[3].body.readUtf8())
            assertEquals(listOf(0L, 6L, 10L), confirmed)
        }

    @Test
    fun `a file the server refuses as too large is not retried`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(413).setBody("""{"code":"payload_too_large","message":"Too large"}"""))

            val refused = assertThrows(UploadRefused::class.java) { kotlinx.coroutines.runBlocking { run() } }

            assertEquals(413, refused.status)
            assertEquals(FailureReason.TOO_LARGE, refused.reason)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun `an upload that is gone after all bytes were sent is done when the server has the file`() =
        runTest {
            existing = "m9"
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"not_found","message":"No such upload"}"""))

            val result = run(saved = url(ID))

            assertEquals(UploadResult.AlreadyOnServer("m9"), result)
            assertEquals(listOf("ab".repeat(32)), lookedUp)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun `an upload that is gone and not on the server starts again`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(410))
            server.enqueue(MockResponse().setResponseCode(201).addHeader("Location", url(NEW_ID)))
            server.enqueue(chunkReply(10, mediaId = "m3"))

            val result = run(saved = url(OLD_ID), chunkBytes = 10)

            assertEquals(UploadResult.Stored("m3"), result)
            assertNull(existing)
            assertEquals(listOf("HEAD", "POST", "PATCH"), List(3) { server.takeRequest() }.map { it.method })
            assertTrue(savedUrls.single().endsWith("/api/v1/uploads/$NEW_ID"))
        }

    @Test
    fun `a server error asks for a retry later`() =
        runTest {
            server.enqueue(offsetReply(0))
            server.enqueue(MockResponse().setResponseCode(503))

            assertThrows(UploadUnavailable::class.java) { kotlinx.coroutines.runBlocking { run(saved = url(ID)) } }
        }

    @Test
    fun `a last chunk answered without a Media-Id is stored only when the server says so`() =
        runTest {
            existing = "m5"
            server.enqueue(offsetReply(6))
            server.enqueue(chunkReply(10))

            assertEquals(UploadResult.Stored("m5"), run(saved = url(ID), chunkBytes = 6))
        }

    @Test
    fun `a last chunk answered without a Media-Id is not stored when the server does not have the file`() =
        runTest {
            existing = null
            server.enqueue(offsetReply(6))
            server.enqueue(chunkReply(10))

            assertThrows(UploadUnavailable::class.java) { kotlinx.coroutines.runBlocking { run(saved = url(ID), chunkBytes = 6) } }
        }

    @Test
    fun `a file that cannot be read is not mistaken for a lost connection`() =
        runTest {
            val shorter =
                object : ByteSource {
                    override val length = 10L

                    override fun open(offset: Long): InputStream = ByteArrayInputStream(ByteArray(3))
                }
            server.enqueue(offsetReply(0))

            assertThrows(SourceUnavailableException::class.java) {
                kotlinx.coroutines.runBlocking { uploader().upload(request(), shorter, url(ID), {}, {}) }
            }
        }

    @Test
    fun `a saved address that is not an upload id is not used`() =
        runTest {
            existing = null
            server.enqueue(MockResponse().setResponseCode(201).addHeader("Location", url(NEW_ID)))
            server.enqueue(chunkReply(10, mediaId = "m4"))

            val result = run(saved = "http://example.com/api/v1/uploads/../../admin", chunkBytes = 10)

            assertEquals(UploadResult.Stored("m4"), result)
            assertEquals(listOf("POST", "PATCH"), List(2) { server.takeRequest() }.map { it.method })
        }

    @Test
    fun `a location that is not an upload id is refused`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(201).addHeader("Location", url("not-an-id")))

            assertThrows(UploadUnavailable::class.java) { kotlinx.coroutines.runBlocking { run() } }
        }

    private companion object {
        const val ID = "0123456789abcdef0123456789abcdef"
        const val OLD_ID = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val NEW_ID = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
    }
}
