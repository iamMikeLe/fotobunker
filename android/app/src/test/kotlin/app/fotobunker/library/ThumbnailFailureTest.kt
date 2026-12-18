package app.fotobunker.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThumbnailFailureTest {
    @Test
    fun `not ready with Retry-After waits at least that long`() {
        assertEquals(ThumbnailFailure.RetryLater(5_000), thumbnailFailure(statusCode = 404, retryAfter = "5", attempt = 0))
    }

    @Test
    fun `repeated not-ready answers back off and are capped`() {
        val early = thumbnailFailure(404, "1", attempt = 1) as ThumbnailFailure.RetryLater
        val late = thumbnailFailure(404, "1", attempt = 6) as ThumbnailFailure.RetryLater

        assertTrue(early.delayMillis in 1_000..late.delayMillis)
        assertEquals(60_000L, late.delayMillis)
    }

    @Test
    fun `not ready without a usable Retry-After still waits a few seconds`() {
        assertEquals(ThumbnailFailure.RetryLater(2_000), thumbnailFailure(404, "soon", attempt = 0))
    }

    @Test
    fun `a 404 without Retry-After means the preview failed for good`() {
        assertEquals(ThumbnailFailure.NoPreview, thumbnailFailure(404, null, attempt = 0))
    }

    @Test
    fun `gives up retrying after the last attempt`() {
        assertEquals(ThumbnailFailure.Unavailable, thumbnailFailure(404, "1", attempt = 8))
    }

    @Test
    fun `other errors leave the placeholder until the next refresh`() {
        assertEquals(ThumbnailFailure.Unavailable, thumbnailFailure(500, null, attempt = 0))
        assertEquals(ThumbnailFailure.Unavailable, thumbnailFailure(null, null, attempt = 0))
    }
}
