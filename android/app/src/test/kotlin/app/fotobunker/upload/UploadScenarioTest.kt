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
    private var lookupFailure: Exception? = null
    private var uploading: suspend (UploadItem, UploadProgress) -> Unit = { _, _ -> }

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
            send = { item, _, progress, _ ->
                uploading(item, progress)
                UploadResult.Stored("id-${item.id}")
            },
        )
    }

    private suspend fun queue(vararg names: String) =
        names.forEach {
            dao.insert(
                UploadItem(sourceUri = "content://$it", displayName = it, kind = MediaKind.PHOTO, mime = "image/jpeg", originalBytes = 3),
            )
        }

    private suspend fun run() = UploadQueueLoop(dao, { true }) { item, count -> processor.process(item, count) }.run()

    private fun item(name: String) = dao.items.first { it.displayName == name }

    private fun answered(status: Int) = UploadUnavailable("The server answered $status", null, status)

    private fun dropped() = UploadUnavailable("The server could not be reached", IOException("reset"))

    private fun allDone() = dao.items.all { it.status == UploadStatus.DONE }

    @Test
    fun `a lookup that answers 503 for ten runs fails nothing and everything uploads when it recovers`() =
        runTest {
            queue("a", "b", "c")
            lookupFailure = answered(503)

            repeat(10) { assertEquals(QueueEnd.RetryLater, run()) }
            assertEquals(listOf(0, 0, 0), dao.items.map { it.attempts })

            lookupFailure = null
            assertEquals(QueueEnd.Finished, run())
            assertTrue(allDone())
        }

    @Test
    fun `a lookup that answers 404, 403 or 302 for twenty runs fails nothing and everything uploads after it`() =
        runTest {
            queue("a", "b", "c")
            for (status in listOf(404, 403, 302)) {
                lookupFailure = UploadRefused(status, FailureReason.REJECTED, "no route")
                repeat(20) { run() }
                assertTrue(dao.items.all { it.status == UploadStatus.QUEUED && it.attempts == 0 })
            }

            lookupFailure = null
            run()
            assertTrue(allDone())
        }

    @Test
    fun `no connection for twenty runs fails nothing`() =
        runTest {
            queue("a", "b", "c")
            lookupFailure = dropped()

            repeat(20) { run() }

            assertTrue(dao.items.all { it.status == UploadStatus.QUEUED && it.attempts == 0 })
        }

    @Test
    fun `a 504 on one item with healthy items behind it fails that item within eight charged runs`() =
        runTest {
            queue("bad", "good-1", "good-2")
            uploading = { item, _ -> if (item.displayName == "bad") throw answered(504) }

            run()
            assertEquals(UploadStatus.DONE, item("good-1").status)
            assertEquals(UploadStatus.DONE, item("good-2").status)

            repeat(UploadProcessor.MAX_ATTEMPTS - 1) { run() }
            assertEquals(UploadStatus.FAILED, item("bad").status)
            assertEquals(FailureReason.TOO_MANY_RETRIES, item("bad").failure)
        }

    @Test
    fun `three items at the front that answer 504 fail one after the other and the healthy ones behind upload`() =
        runTest {
            queue("bad-1", "bad-2", "bad-3", "good-1", "good-2")
            uploading = { item, _ -> if (item.displayName.startsWith("bad")) throw answered(504) }

            repeat(UploadProcessor.MAX_ATTEMPTS * 4) { run() }

            assertEquals(UploadStatus.DONE, item("good-1").status)
            assertEquals(UploadStatus.DONE, item("good-2").status)
            assertTrue(listOf("bad-1", "bad-2", "bad-3").all { item(it).status == UploadStatus.FAILED })
        }

    @Test
    fun `504 on every upload fails at most one item per eight runs and everything left uploads after recovery`() =
        runTest {
            queue("a", "b", "c", "d")
            uploading = { _, _ -> throw answered(504) }

            repeat(UploadProcessor.MAX_ATTEMPTS) { run() }
            assertEquals(1, dao.items.count { it.status == UploadStatus.FAILED })

            uploading = { _, _ -> }
            run()
            assertEquals(3, dao.items.count { it.status == UploadStatus.DONE })
        }

    @Test
    fun `an upload that answers 500 for a few runs loses little and recovers`() =
        runTest {
            queue("a", "b", "c", "d")
            uploading = { _, _ -> throw answered(500) }

            repeat(5) { assertEquals(QueueEnd.RetryLater, run()) }
            assertEquals(listOf(5, 0, 0, 0), dao.items.map { it.attempts })

            uploading = { _, _ -> }
            assertEquals(QueueEnd.Finished, run())
            assertTrue(allDone())
        }

    @Test
    fun `an outage that starts in the middle of an upload costs one attempt on one item`() =
        runTest {
            queue("a", "b", "c")
            uploading = { item, _ ->
                if (item.displayName == "a") {
                    lookupFailure = dropped() // the network goes away while this item is uploading
                    throw dropped()
                }
            }

            repeat(20) { run() }

            assertEquals(listOf(1, 0, 0), dao.items.map { it.attempts })
            lookupFailure = null
            uploading = { _, _ -> }
            run()
            assertTrue(allDone())
        }

    @Test
    fun `a drop with progress at the front does not keep the items behind it from uploading in the same run`() =
        runTest {
            queue("front", "behind-1", "behind-2")
            uploading = { item, progress ->
                if (item.displayName == "front") {
                    progress.onConfirmed(100)
                    throw dropped()
                }
            }

            assertEquals(QueueEnd.RetryLater, run())

            assertEquals(UploadStatus.DONE, item("behind-1").status)
            assertEquals(UploadStatus.DONE, item("behind-2").status)
            assertEquals(0, item("front").attempts)
        }

    @Test
    fun `an upload that the server loses and starts again every time ends failed`() =
        runTest {
            queue("lost", "good")
            var number = 0
            uploading = { item, progress ->
                if (item.displayName == "lost") {
                    progress.onUrl("http://localhost/api/v1/uploads/${"%032x".format(++number)}")
                    progress.onConfirmed(50)
                    throw dropped()
                }
            }

            repeat(UploadProcessor.MAX_ATTEMPTS + 1) { run() }

            assertEquals(UploadStatus.FAILED, item("lost").status)
            assertEquals(UploadStatus.DONE, item("good").status)
        }
}
