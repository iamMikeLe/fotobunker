package app.fotobunker.upload

import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.PassThroughOptimiser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant

/** The real processor and the real loop together, run after run like WorkManager runs the worker. */
class UploadScenarioTest {
    @get:Rule val folder = TemporaryFolder()

    private val dao = FakeUploadDao()
    private val bytes = "abc".toByteArray()
    private var lookupFailure: UploadUnavailable? = null
    private var uploadFailure: (UploadItem) -> UploadUnavailable? = { null }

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

    private val processor by lazy {
        UploadProcessor(
            queue = dao,
            media = media,
            lookup = { lookupFailure?.let { throw it } },
            photoOptimiser = PassThroughOptimiser(),
            videoOptimiser = PassThroughOptimiser(),
            files = OptimisedFiles(folder.newFolder("optimise")),
            presetName = { "balanced" },
            send = { item, _, _, _ -> uploadFailure(item)?.let { throw it } ?: UploadResult.Stored("id-${item.id}") },
        )
    }

    private suspend fun queue(vararg names: String) =
        names.forEach {
            dao.insert(
                UploadItem(sourceUri = "content://$it", displayName = it, kind = MediaKind.PHOTO, mime = "image/jpeg", originalBytes = 3),
            )
        }

    private suspend fun run() = UploadQueueLoop(dao, { true }) { item, count -> processor.process(item, count) }.run()

    private fun status(name: String) = dao.items.first { it.displayName == name }.status

    private fun server(status: Int) = UploadUnavailable("The server answered $status", null, status)

    @Test
    fun `a lookup that answers 503 for ten runs fails nothing and everything uploads when it recovers`() =
        runTest {
            queue("a", "b", "c")
            lookupFailure = server(503)

            repeat(10) { assertEquals(QueueEnd.RetryLater, run()) }
            assertEquals(listOf(0, 0, 0), dao.items.map { it.attempts })

            lookupFailure = null
            assertEquals(QueueEnd.Finished, run())
            assertTrue(dao.items.all { it.status == UploadStatus.DONE })
        }

    @Test
    fun `no connection for twenty runs fails nothing`() =
        runTest {
            queue("a", "b", "c")
            lookupFailure = UploadUnavailable("The server could not be reached", IOException("offline"))

            repeat(20) { run() }

            assertTrue(dao.items.all { it.status == UploadStatus.QUEUED && it.attempts == 0 })
        }

    @Test
    fun `a gateway error from the upload fails nothing either`() =
        runTest {
            queue("a", "b")
            uploadFailure = { server(502) }

            repeat(20) { run() }

            assertTrue(dao.items.all { it.status == UploadStatus.QUEUED && it.attempts == 0 })
        }

    @Test
    fun `an upload that answers 500 to everything for a few runs loses little and recovers`() =
        runTest {
            queue("a", "b", "c", "d")
            uploadFailure = { server(500) }

            repeat(5) { assertEquals(QueueEnd.RetryLater, run()) }
            assertEquals(listOf(5, 0, 0, 0), dao.items.map { it.attempts })

            uploadFailure = { null }
            assertEquals(QueueEnd.Finished, run())
            assertTrue(dao.items.all { it.status == UploadStatus.DONE })
        }

    @Test
    fun `one bad item at the front fails at its limit while the healthy ones behind upload at once`() =
        runTest {
            queue("bad", "good-1", "good-2")
            uploadFailure = { if (it.displayName == "bad") server(500) else null }

            run()
            assertEquals(UploadStatus.DONE, status("good-1"))
            assertEquals(UploadStatus.DONE, status("good-2"))

            repeat(UploadProcessor.MAX_ATTEMPTS - 1) { run() }
            assertEquals(UploadStatus.FAILED, status("bad"))
            assertEquals(FailureReason.TOO_MANY_RETRIES, dao.items.first { it.displayName == "bad" }.failure)
        }

    @Test
    fun `three bad items at the front do not keep the healthy ones behind from uploading`() =
        runTest {
            queue("bad-1", "bad-2", "bad-3", "good-1", "good-2")
            uploadFailure = { if (it.displayName.startsWith("bad")) server(500) else null }

            repeat(UploadProcessor.MAX_ATTEMPTS * 4) { run() }

            assertEquals(UploadStatus.DONE, status("good-1"))
            assertEquals(UploadStatus.DONE, status("good-2"))
            assertTrue(listOf("bad-1", "bad-2", "bad-3").all { status(it) == UploadStatus.FAILED })
        }
}
