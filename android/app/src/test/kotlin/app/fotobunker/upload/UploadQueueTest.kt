package app.fotobunker.upload

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadQueueTest {
    private val dao = FakeUploadDao()
    private val picked = "content://media/picker/0/com.android.providers.media.photopicker/media/1000012345"
    private val original = "content://media/external/images/media/42"
    private var originals = mapOf<String, String>()

    private val media =
        object : MediaAccess {
            override fun resolvePicked(uri: String): String = originals[uri] ?: uri

            override fun describe(uri: String) =
                when (uri) {
                    original -> MediaDescription("IMG_20260101_101010.jpg", "image/jpeg", 2_000)
                    else -> MediaDescription("1000012345.jpg", "image/jpeg", 2_000)
                }

            override fun open(uri: String) = error("not used")

            override fun inspect(
                uri: String,
                kind: MediaKind,
            ) = error("not used")
        }

    private fun queue() = UploadQueue(dao, media, now = { 10 })

    @Test
    fun `a picked file found in the media store is queued from the original with its real name`() =
        runTest {
            originals = mapOf(picked to original)

            queue().enqueue(listOf(picked))

            val item = dao.items.single()
            assertEquals(original, item.sourceUri)
            assertEquals("IMG_20260101_101010.jpg", item.displayName)
        }

    @Test
    fun `a picked file with no original is queued as the picked copy`() =
        runTest {
            queue().enqueue(listOf(picked))

            assertEquals(picked, dao.items.single().sourceUri)
        }

    @Test
    fun `a picked file that auto-backup already queued is not queued twice`() =
        runTest {
            originals = mapOf(picked to original)
            queue().enqueueDescribed(listOf(QueuedCandidate(original, media.describe(original))))

            val added = queue().enqueue(listOf(picked))

            assertEquals(0, added)
            assertEquals(1, dao.items.size)
        }
}
