package app.fotobunker.library

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ThumbnailFailureTest {
    private val notReady = "derivative_not_ready"

    @Test
    fun `not ready with Retry-After waits at least that long`() {
        assertEquals(ThumbnailFailure.RetryLater(5_000), thumbnailFailure(404, notReady, retryAfter = "5", attempt = 0))
    }

    @Test
    fun `repeated not-ready answers back off and are capped`() {
        val early = thumbnailFailure(404, notReady, "1", attempt = 1) as ThumbnailFailure.RetryLater
        val late = thumbnailFailure(404, notReady, "1", attempt = 6) as ThumbnailFailure.RetryLater

        assertTrue(early.delayMillis in 1_000..late.delayMillis)
        assertEquals(60_000L, late.delayMillis)
    }

    @Test
    fun `not ready without a usable Retry-After still waits a few seconds`() {
        assertEquals(ThumbnailFailure.RetryLater(2_000), thumbnailFailure(404, notReady, "soon", attempt = 0))
    }

    @Test
    fun `derivative_failed means the preview failed for good`() {
        assertEquals(ThumbnailFailure.NoPreview, thumbnailFailure(404, "derivative_failed", null, attempt = 0))
    }

    @Test
    fun `a missing item is a placeholder that is not asked for again`() {
        assertEquals(ThumbnailFailure.Unavailable, thumbnailFailure(404, "not_found", null, attempt = 0))
    }

    @Test
    fun `without an error code the Retry-After header decides`() {
        assertEquals(ThumbnailFailure.RetryLater(3_000), thumbnailFailure(404, null, "3", attempt = 0))
        assertEquals(ThumbnailFailure.NoPreview, thumbnailFailure(404, null, null, attempt = 0))
    }

    @Test
    fun `gives up retrying after the last attempt`() {
        assertEquals(ThumbnailFailure.Unavailable, thumbnailFailure(404, notReady, "1", attempt = 8))
    }

    @Test
    fun `network and server errors are transient, other answers are final`() {
        assertEquals(ThumbnailFailure.Transient, thumbnailFailure(null, null, null, attempt = 0))
        assertEquals(ThumbnailFailure.Transient, thumbnailFailure(503, null, null, attempt = 0))
        assertEquals(ThumbnailFailure.Unavailable, thumbnailFailure(403, null, null, attempt = 0))
    }
}

class ErrorCodeInterceptorTest {
    private val server = MockWebServer()
    private val client = OkHttpClient.Builder().addInterceptor(ErrorCodeInterceptor()).build()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.shutdown()

    private fun get(): okhttp3.Response = client.newCall(Request.Builder().url(server.url("/thumb")).build()).execute()

    @Test
    fun `copies the error code of a JSON error body into a header and leaves the body readable`() {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"derivative_not_ready","message":"soon"}"""))

        get().use { response ->
            assertEquals("derivative_not_ready", response.header(ERROR_CODE_HEADER))
            assertEquals("""{"code":"derivative_not_ready","message":"soon"}""", response.body.string())
        }
    }

    @Test
    fun `leaves successful answers and bodies that are not JSON alone`() {
        server.enqueue(MockResponse().setBody("image bytes"))
        server.enqueue(MockResponse().setResponseCode(404).setBody("<html>nope</html>"))

        get().use { assertEquals(null, it.header(ERROR_CODE_HEADER)) }
        get().use { assertEquals(null, it.header(ERROR_CODE_HEADER)) }
    }
}
