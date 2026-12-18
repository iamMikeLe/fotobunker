package app.fotobunker.upload

import app.fotobunker.optimise.PassThroughOptimiser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.time.Instant

class UploadProcessorTest {
    private val dao = FakeUploadDao()
    private var existing: String? = null
    private var uploadOutcome: () -> UploadResult = { UploadResult.Stored("new-id") }
    private val bytes = "abc".toByteArray()

    private val media =
        object : MediaAccess {
            override fun describe(uri: String) = error("not used")

            override fun open(uri: String) =
                object : ByteSource {
                    override val length = bytes.size.toLong()

                    override fun open(offset: Long): InputStream = ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
                }

            override fun inspect(
                uri: String,
                kind: MediaKind,
            ) = MediaDetails(takenAt = Instant.parse("2026-12-12T14:10:00Z"), timezone = "Europe/Zurich", width = 4000, height = 3000)
        }

    private fun processor() =
        UploadProcessor(
            queue = dao,
            media = media,
            lookup = { existing },
            photoOptimiser = PassThroughOptimiser(),
            videoOptimiser = PassThroughOptimiser(),
            send = { _, _, _ -> uploadOutcome() },
        )

    private suspend fun queued(): UploadItem {
        val id =
            dao.insert(
                UploadItem(
                    sourceUri = "content://a",
                    displayName = "a.jpg",
                    kind = MediaKind.PHOTO,
                    mime = "image/jpeg",
                    originalBytes = 3,
                ),
            )
        return dao.get(id)!!
    }

    @Test
    fun `a file the server already has is marked a duplicate and never uploaded`() =
        runTest {
            existing = "6f1c"
            uploadOutcome = { error("must not upload") }

            val outcome = processor().process(queued())

            assertEquals(ProcessOutcome.Finished, outcome)
            val item = dao.items.single()
            assertEquals(UploadStatus.DUPLICATE, item.status)
            assertEquals("6f1c", item.mediaId)
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", item.sha256)
        }

    @Test
    fun `a new file is hashed, optimised and uploaded`() =
        runTest {
            val outcome = processor().process(queued())

            assertEquals(ProcessOutcome.Finished, outcome)
            val item = dao.items.single()
            assertEquals(UploadStatus.DONE, item.status)
            assertEquals("new-id", item.mediaId)
            assertEquals(3L, item.optimisedBytes)
        }

    @Test
    fun `a refusal marks the item failed without retrying`() =
        runTest {
            uploadOutcome = { throw UploadRefused(422, FailureReason.REJECTED, "bad checksum") }

            val outcome = processor().process(queued())

            assertEquals(ProcessOutcome.Finished, outcome)
            assertEquals(UploadStatus.FAILED, dao.items.single().status)
            assertEquals(FailureReason.REJECTED, dao.items.single().failure)
        }

    @Test
    fun `a network error keeps the item queued with its attempt counted`() =
        runTest {
            uploadOutcome = { throw UploadUnavailable("offline", null) }

            val outcome = processor().process(queued())

            assertEquals(ProcessOutcome.RetryLater, outcome)
            val item = dao.items.single()
            assertEquals(UploadStatus.QUEUED, item.status)
            assertEquals(1, item.attempts)
            assertNull(item.failure)
        }

    @Test
    fun `an item that keeps failing to reach the server is failed after the last attempt`() =
        runTest {
            uploadOutcome = { throw UploadUnavailable("offline", null) }
            val item = queued().copy(attempts = UploadProcessor.MAX_ATTEMPTS - 1)
            dao.update(item)

            processor().process(item)

            assertEquals(UploadStatus.FAILED, dao.items.single().status)
            assertEquals(FailureReason.TOO_MANY_RETRIES, dao.items.single().failure)
        }
}
