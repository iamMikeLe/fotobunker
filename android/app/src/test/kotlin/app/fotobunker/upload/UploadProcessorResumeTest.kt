package app.fotobunker.upload

import app.fotobunker.optimise.FileByteSource
import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.OptimiserInput
import app.fotobunker.optimise.OptimiserOutput
import app.fotobunker.optimise.PassThroughOptimiser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant

class UploadProcessorResumeTest {
    @get:Rule val folder = TemporaryFolder()

    private val dao = FakeUploadDao()
    private var bytes = "abc".toByteArray()
    private var presetNow = "balanced"
    private var existing: String? = null
    private var lookupError: Exception? = null
    private var sending: suspend (UploadItem, UploadProgress) -> UploadResult = { _, _ -> UploadResult.Stored("new-id") }
    private val sentUrls = mutableListOf<String?>()
    private val sent = mutableListOf<Sent>()

    /** What reached the server's side of a send: the bytes, their checksum and the details that describe them. */
    private data class Sent(
        val bytes: String,
        val sha256: String?,
        val mime: String,
        val width: Int?,
        val height: Int?,
    )

    private val directory by lazy { folder.newFolder("optimise") }
    private val files by lazy { OptimisedFiles(directory) }
    private val optimiser = FileOptimiser()

    /** Writes a real file like the photo optimiser does, and counts how often it was asked to. */
    private inner class FileOptimiser : Optimiser {
        var calls = 0

        override suspend fun optimise(
            input: OptimiserInput,
            onProgress: (Float) -> Unit,
        ): OptimiserOutput {
            val file = File(directory, "photo-${++calls}.webp").apply { writeText("xy") }
            return OptimiserOutput(
                FileByteSource(file),
                "image/webp",
                isOriginal = false,
                width = 2000,
                height = 1500,
                preset = presetNow,
                cleanup = { file.delete() },
            )
        }
    }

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

    private fun processor(photo: Optimiser = optimiser) =
        UploadProcessor(
            queue = dao,
            media = media,
            lookup = { lookupError?.let { throw it } ?: existing },
            photoOptimiser = photo,
            videoOptimiser = PassThroughOptimiser(),
            files = files,
            presetName = { presetNow },
            send = { item, source, progress, _ ->
                sentUrls += item.uploadUrl
                sent += Sent(source.open(0).use { String(it.readBytes()) }, item.uploadSha256, item.mime, item.width, item.height)
                sending(item, progress)
            },
        )

    private suspend fun queued(name: String = "a"): UploadItem {
        val id =
            dao.insert(
                UploadItem(
                    sourceUri = "content://$name",
                    displayName = "$name.jpg",
                    kind = MediaKind.PHOTO,
                    mime = "image/jpeg",
                    originalBytes = 3,
                ),
            )
        return checkNotNull(dao.get(id))
    }

    private fun lostConnectionAfter(
        offset: Long,
        url: String = ADDRESS,
    ): suspend (UploadItem, UploadProgress) -> UploadResult =
        { item, progress ->
            // An upload that is resumed keeps its address; only a new one is announced.
            if (item.uploadUrl == null) progress.onUrl(url)
            progress.onConfirmed(offset)
            throw UploadUnavailable("The server could not be reached", IOException("reset"))
        }

    private fun sha256Of(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun fileOf(item: UploadItem) = File(directory, checkNotNull(item.optimisedFile))

    @Test
    fun `a drop after progress resumes the same file and address without optimising again`() =
        runTest {
            sending = lostConnectionAfter(1)
            assertEquals(ProcessOutcome.ItemFailedFree, processor().process(queued()))
            val saved = dao.items.single()
            val file = fileOf(saved)
            assertTrue(file.exists())
            assertEquals(ADDRESS, saved.uploadUrl)

            sending = { _, _ -> UploadResult.Stored("new-id") }
            assertEquals(ProcessOutcome.Finished, processor().process(saved))

            assertEquals(1, optimiser.calls)
            assertEquals(listOf<String?>(null, ADDRESS), sentUrls)
            // Both sends carry the optimised bytes with their own checksum and mime, never the original's.
            val optimised = Sent("xy", sha256Of("xy"), "image/webp", 2000, 1500)
            assertEquals(listOf(optimised, optimised), sent)
            val done = dao.items.single()
            assertEquals(UploadStatus.DONE, done.status)
            assertEquals(2L, done.optimisedBytes)
            assertNull(done.optimisedFile)
            assertFalse(file.exists())
        }

    @Test
    fun `a changed preset optimises again, drops the old address and removes the old file`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor().process(queued())
            val saved = dao.items.single()
            val oldFile = fileOf(saved)

            presetNow = "space_saver"
            sending = { _, _ -> UploadResult.Stored("new-id") }
            processor().process(saved)

            assertEquals(2, optimiser.calls)
            assertEquals(listOf<String?>(null, null), sentUrls)
            assertFalse(oldFile.exists())
            assertEquals(UploadStatus.DONE, dao.items.single().status)
        }

    @Test
    fun `a file of the wrong size is never reused`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor().process(queued())
            val saved = dao.items.single()
            fileOf(saved).writeText("x") // as if the process died while it was written

            sending = { _, _ -> UploadResult.Stored("new-id") }
            processor().process(saved)

            assertEquals(2, optimiser.calls)
            assertEquals(listOf<String?>(null, null), sentUrls)
        }

    @Test
    fun `a file the system cleared between runs is optimised again`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor().process(queued())
            val saved = dao.items.single()
            fileOf(saved).delete()

            sending = { _, _ -> UploadResult.Stored("new-id") }
            assertEquals(ProcessOutcome.Finished, processor().process(saved))

            assertEquals(2, optimiser.calls)
            assertEquals(UploadStatus.DONE, dao.items.single().status)
        }

    @Test
    fun `a file the system clears while uploading is optimised again and the item is not failed for good`() =
        runTest {
            sending = { _, progress ->
                progress.onUrl(ADDRESS)
                directory.listFiles().orEmpty().forEach { it.delete() }
                throw UploadUnavailable("The server could not be reached", FileNotFoundException("gone"))
            }
            assertEquals(ProcessOutcome.ItemFailed, processor().process(queued()))
            val requeued = dao.items.single()
            assertEquals(UploadStatus.QUEUED, requeued.status)
            assertEquals(1, requeued.attempts)
            assertNull(requeued.failure)
            assertNull(requeued.optimisedFile)
            assertNull(requeued.uploadUrl)

            sending = { _, _ -> UploadResult.Stored("new-id") }
            processor().process(requeued)

            assertEquals(2, optimiser.calls)
            assertEquals(UploadStatus.DONE, dao.items.single().status)
        }

    @Test
    fun `a file is removed when the item fails for good`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor().process(queued())
            val file = fileOf(dao.items.single())

            sending = { _, _ -> throw UploadRefused(422, FailureReason.REJECTED, "no") }
            processor().process(dao.items.single())

            assertEquals(UploadStatus.FAILED, dao.items.single().status)
            assertNull(dao.items.single().optimisedFile)
            assertFalse(file.exists())
        }

    @Test
    fun `a file is removed when the server turns out to have the photo already`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor().process(queued())
            val file = fileOf(dao.items.single())

            existing = "6f1c"
            processor().process(dao.items.single())

            assertEquals(UploadStatus.DUPLICATE, dao.items.single().status)
            assertFalse(file.exists())
        }

    @Test
    fun `an upload of the original resumes through its saved address`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor(PassThroughOptimiser()).process(queued())
            assertNull(dao.items.single().optimisedFile)

            sending = { _, _ -> UploadResult.Stored("new-id") }
            processor(PassThroughOptimiser()).process(dao.items.single())

            assertEquals(listOf<String?>(null, ADDRESS), sentUrls)
        }

    @Test
    fun `a server that keeps failing ends in failure even when some bytes get through each time`() =
        runTest {
            var offset = 0L
            sending = { _, progress ->
                progress.onConfirmed(offset++)
                throw UploadUnavailable("The server answered 503", null, 503)
            }
            var item = queued()
            val outcomes = mutableListOf<ProcessOutcome>()
            repeat(UploadProcessor.MAX_ATTEMPTS) {
                outcomes += processor().process(item)
                item = dao.items.single()
            }

            assertEquals(List(UploadProcessor.MAX_ATTEMPTS - 1) { ProcessOutcome.ItemFailed } + ProcessOutcome.Finished, outcomes)
            assertEquals(UploadStatus.FAILED, item.status)
            assertEquals(FailureReason.TOO_MANY_RETRIES, item.failure)
            assertNull(item.optimisedFile)
        }

    @Test
    fun `a long upload over a flaky connection that keeps advancing never fails`() =
        runTest {
            var offset = 0L
            sending = { _, progress ->
                progress.onConfirmed(++offset)
                throw UploadUnavailable("The server could not be reached", IOException("reset"))
            }
            var item = queued()
            repeat(UploadProcessor.MAX_ATTEMPTS * 3) {
                assertEquals(ProcessOutcome.ItemFailedFree, processor().process(item))
                item = dao.items.single()
            }

            assertEquals(UploadStatus.QUEUED, item.status)
            assertEquals(0, item.attempts)
        }

    @Test
    fun `a connection that drops without getting any further fails after the last attempt`() =
        runTest {
            sending = lostConnectionAfter(5)
            var item = queued()
            repeat(UploadProcessor.MAX_ATTEMPTS + 1) {
                processor().process(item)
                item = dao.items.single()
            }

            assertEquals(UploadStatus.FAILED, item.status)
            assertEquals(FailureReason.TOO_MANY_RETRIES, item.failure)
        }

    @Test
    fun `a dropped file puts the original's size back when the photo is then uploaded unchanged`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor().process(queued())
            assertEquals(2000, dao.items.single().width)

            presetNow = "space_saver"
            sending = { _, _ -> UploadResult.Stored("new-id") }
            processor(PassThroughOptimiser()).process(dao.items.single())

            assertEquals(Sent("abc", sha256Of("abc"), "image/jpeg", 4000, 3000), sent.last())
        }

    @Test
    fun `a file that changed on the phone is hashed again and leaves nothing behind`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor().process(queued())
            val file = fileOf(dao.items.single())

            sending = { _, _ -> throw UploadRefused(422, FailureReason.REJECTED, "x", code = "checksum_mismatch") }
            processor().process(dao.items.single())

            val requeued = dao.items.single()
            assertTrue(requeued.rehashed)
            assertNull(requeued.optimisedFile)
            assertNull(requeued.uploadUrl)
            assertFalse(file.exists())
        }

    @Test
    fun `an original that got shorter is hashed again and never resumed through the old address`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor(PassThroughOptimiser()).process(queued())

            bytes = "ab".toByteArray()
            sending = { _, _ -> UploadResult.Stored("new-id") }
            processor(PassThroughOptimiser()).process(dao.items.single())

            assertEquals(listOf<String?>(null, null), sentUrls)
            assertEquals(Sent("ab", sha256Of("ab"), "image/jpeg", 4000, 3000), sent.last())
            assertEquals(2L, dao.items.single().originalBytes)
        }

    @Test
    fun `an original that got shorter drops the kept file and optimises again`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor().process(queued())
            val file = fileOf(dao.items.single())

            bytes = "ab".toByteArray()
            sending = { _, _ -> UploadResult.Stored("new-id") }
            processor().process(dao.items.single())

            assertEquals(2, optimiser.calls)
            assertEquals(listOf<String?>(null, null), sentUrls)
            assertFalse(file.exists())
            assertEquals(Sent("xy", sha256Of("xy"), "image/webp", 2000, 1500), sent.last())
        }

    @Test
    fun `a new address does not restart the count, so an upload the server loses every time ends failed`() =
        runTest {
            var number = 0
            sending = { _, progress ->
                progress.onUrl("http://localhost/api/v1/uploads/${"%032x".format(++number)}")
                progress.onConfirmed(5)
                throw UploadUnavailable("The server could not be reached", IOException("reset"))
            }
            var item = queued()

            repeat(UploadProcessor.MAX_ATTEMPTS + 1) {
                processor().process(item)
                item = dao.items.single()
            }

            assertEquals(UploadStatus.FAILED, item.status)
            assertEquals(FailureReason.TOO_MANY_RETRIES, item.failure)
        }

    @Test
    fun `a cache file that cannot be read is requeued as a lost file, not failed as an unreadable original`() =
        runTest {
            sending = { _, progress ->
                progress.onUrl(ADDRESS)
                directory.listFiles().orEmpty().forEach { it.delete() }
                throw SourceUnavailableException("The file cannot be opened")
            }

            assertEquals(ProcessOutcome.ItemFailed, processor().process(queued()))

            val requeued = dao.items.single()
            assertEquals(UploadStatus.QUEUED, requeued.status)
            assertEquals(1, requeued.attempts)
            assertNull(requeued.optimisedFile)
            assertNull(requeued.uploadUrl)
        }

    @Test
    fun `an original that got longer is hashed again too`() =
        runTest {
            sending = lostConnectionAfter(1)
            processor(PassThroughOptimiser()).process(queued())

            bytes = "abcd".toByteArray()
            sending = { _, _ -> UploadResult.Stored("new-id") }
            processor(PassThroughOptimiser()).process(dao.items.single())

            assertEquals(listOf<String?>(null, null), sentUrls)
            assertEquals(Sent("abcd", sha256Of("abcd"), "image/jpeg", 4000, 3000), sent.last())
        }

    @Test
    fun `a lookup that is refused stops the run without costing an attempt or failing the item`() =
        runTest {
            lookupError = UploadRefused(404, FailureReason.REJECTED, "no route")

            assertEquals(ProcessOutcome.ServerUnavailable, processor().process(queued()))

            val item = dao.items.single()
            assertEquals(UploadStatus.QUEUED, item.status)
            assertEquals(0, item.attempts)
        }

    @Test
    fun `a file that disappears counts as a failure, and the item behind it is still uploaded`() =
        runTest {
            queued("lost")
            queued("fine")
            sending = { item, _ ->
                if (item.sourceUri == "content://lost") {
                    directory.listFiles().orEmpty().forEach { it.delete() }
                    throw UploadUnavailable("The server could not be reached", FileNotFoundException("gone"))
                }
                UploadResult.Stored("new-id")
            }
            val loop = UploadQueueLoop(dao, { true }) { item, count -> processor().process(item, count) }

            repeat(UploadProcessor.MAX_ATTEMPTS) { loop.run() }

            val byUri = dao.items.associateBy { it.sourceUri }
            assertEquals(UploadStatus.DONE, byUri.getValue("content://fine").status)
            assertEquals(UploadStatus.FAILED, byUri.getValue("content://lost").status)
            assertEquals(FailureReason.TOO_MANY_RETRIES, byUri.getValue("content://lost").failure)
        }

    private companion object {
        const val ADDRESS = "http://localhost/api/v1/uploads/0123456789abcdef0123456789abcdef"
        const val OTHER_ADDRESS = "http://localhost/api/v1/uploads/fedcba9876543210fedcba9876543210"
    }
}
