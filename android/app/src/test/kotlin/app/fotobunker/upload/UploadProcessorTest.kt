package app.fotobunker.upload

import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.OptimiserInput
import app.fotobunker.optimise.OptimiserOutput
import app.fotobunker.optimise.PassThroughOptimiser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.time.Instant

class UploadProcessorTest {
    private val dao = FakeUploadDao()
    private var existing: String? = null
    private var uploadOutcome: () -> UploadResult = { UploadResult.Stored("new-id") }
    private var lookupFailure: UploadUnavailable? = null
    private var brokenUri: String? = null
    private var sentPreset: String? = null
    private var photoOptimiser: Optimiser = PassThroughOptimiser()
    private var inspections = 0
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
            ): MediaDetails {
                inspections++
                if (uri == brokenUri) throw SourceUnavailableException("broken file")
                return MediaDetails(
                    takenAt = Instant.parse("2026-12-12T14:10:00Z"),
                    timezone = "Europe/Zurich",
                    width = 4000,
                    height = 3000,
                )
            }
        }

    private fun processor() =
        UploadProcessor(
            queue = dao,
            media = media,
            lookup = { lookupFailure?.let { throw it } ?: existing },
            photoOptimiser = photoOptimiser,
            videoOptimiser = PassThroughOptimiser(),
            files = OptimisedFiles(File("build/unused-optimise")),
            presetName = { "balanced" },
            send = { _, _, _, preset ->
                sentPreset = preset
                uploadOutcome()
            },
        )

    private suspend fun queued(uri: String = "content://a"): UploadItem {
        val id =
            dao.insert(
                UploadItem(
                    sourceUri = uri,
                    displayName = "a.jpg",
                    kind = MediaKind.PHOTO,
                    mime = "image/jpeg",
                    originalBytes = 3,
                ),
            )
        return checkNotNull(dao.get(id))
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

            assertEquals(ProcessOutcome.ItemFailed, outcome)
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

    @Test
    fun `a file that cannot be read fails alone and the next one is still uploaded`() =
        runTest {
            brokenUri = "content://broken"
            queued("content://broken")
            queued("content://good")

            while (true) {
                val next = dao.next(includeVideos = true, afterId = 0) ?: break
                assertEquals(ProcessOutcome.Finished, processor().process(next))
            }

            val byUri = dao.items.associateBy { it.sourceUri }
            assertEquals(UploadStatus.FAILED, byUri.getValue("content://broken").status)
            assertEquals(FailureReason.SOURCE_UNAVAILABLE, byUri.getValue("content://broken").failure)
            assertEquals(UploadStatus.DONE, byUri.getValue("content://good").status)
        }

    @Test
    fun `a failed server check keeps the hash and details, and the retry does not hash again`() =
        runTest {
            lookupFailure = UploadUnavailable("offline", null)
            val item = queued()

            assertEquals(ProcessOutcome.ServerUnavailable, processor().process(item))

            val saved = dao.items.single()
            assertEquals(UploadStatus.QUEUED, saved.status)
            assertEquals(0, saved.attempts)
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", saved.sha256)
            assertEquals(4000, saved.width)
            assertEquals(1, inspections)

            lookupFailure = null
            assertEquals(ProcessOutcome.Finished, processor().process(saved))
            assertEquals(1, inspections)
            assertEquals(UploadStatus.DONE, dao.items.single().status)
        }

    @Test
    fun `a checksum mismatch hashes the file again once and then fails for good`() =
        runTest {
            uploadOutcome = { throw UploadRefused(422, FailureReason.REJECTED, "x", code = "checksum_mismatch") }
            queued()

            assertEquals(ProcessOutcome.Finished, processor().process(dao.items.single()))
            val requeued = dao.items.single()
            assertEquals(UploadStatus.QUEUED, requeued.status)
            assertNull(requeued.sha256)
            assertNull(requeued.uploadUrl)
            assertTrue(requeued.rehashed)

            assertEquals(ProcessOutcome.Finished, processor().process(requeued))
            assertEquals(UploadStatus.FAILED, dao.items.single().status)
            assertEquals(2, inspections)
        }

    @Test
    fun `retrying a failed item clears its hashes so the file is read again`() =
        runTest {
            val failed =
                queued().copy(
                    sha256 = "aa",
                    uploadSha256 = "bb",
                    optimisedBytes = 3,
                    uploadUrl = "u",
                    rehashed = true,
                    status = UploadStatus.FAILED,
                )

            val retried = failed.retry()

            assertNull(retried.sha256)
            assertNull(retried.uploadSha256)
            assertNull(retried.optimisedBytes)
            assertNull(retried.uploadUrl)
            assertEquals(false, retried.rehashed)
            assertEquals(UploadStatus.QUEUED, retried.status)
        }

    @Test
    fun `an optimised photo records its new size and HDR state and tells the server the preset`() =
        runTest {
            photoOptimiser =
                object : Optimiser {
                    override suspend fun optimise(
                        input: OptimiserInput,
                        onProgress: (Float) -> Unit,
                    ) = OptimiserOutput(
                        input.source,
                        "image/jpeg",
                        isOriginal = false,
                        width = 2000,
                        height = 1500,
                        hdr = true,
                        preset = "balanced",
                    )
                }

            processor().process(queued())

            val item = dao.items.single()
            assertEquals(2000, item.width)
            assertEquals(1500, item.height)
            assertTrue(item.hdr)
            assertEquals("balanced", sentPreset)
        }

    @Test
    fun `a file uploaded unchanged names no preset`() =
        runTest {
            processor().process(queued())

            assertNull(sentPreset)
        }
}
