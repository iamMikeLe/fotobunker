package app.fotobunker.upload

import app.fotobunker.optimise.OptimisedFiles
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OptimisedFileCleanupTest {
    @get:Rule val folder = TemporaryFolder()

    private val dao = FakeUploadDao()
    private val guard = UploadItemGuard()
    private val directory by lazy { folder.newFolder("optimise") }
    private val cleanup by lazy { OptimisedFileCleanup(dao, OptimisedFiles(directory), guard) }

    private fun file(name: String) = File(directory, name).apply { writeText("data") }

    private suspend fun item(
        name: String,
        status: UploadStatus,
        optimisedFile: String?,
    ) = dao.insert(
        UploadItem(
            sourceUri = "content://$name",
            displayName = name,
            kind = MediaKind.PHOTO,
            mime = "image/jpeg",
            originalBytes = 3,
            status = status,
            optimisedFile = optimisedFile,
        ),
    )

    @Test
    fun `files no waiting item uses are removed and files in use are kept`() =
        runTest {
            val inUse = file("in-use.webp")
            val leftover = file("leftover.webp")
            val ofFailed = file("failed.webp")
            val half = file("original-1234")
            item("waiting", UploadStatus.QUEUED, "in-use.webp")
            item("failed", UploadStatus.FAILED, "failed.webp")

            cleanup.removeUnused()

            assertTrue(inUse.exists())
            assertFalse(leftover.exists())
            assertFalse(ofFailed.exists())
            assertFalse(half.exists())
        }

    @Test
    fun `nothing is removed while an item is being processed`() =
        runTest {
            val leftover = file("leftover.webp")
            val release = CompletableDeferred<Unit>()
            val processing = launch(start = CoroutineStart.UNDISPATCHED) { guard.hold { release.await() } }
            val cleaning = launch(start = CoroutineStart.UNDISPATCHED) { cleanup.removeUnused() }

            assertTrue(leftover.exists())
            release.complete(Unit)
            processing.join()
            cleaning.join()

            assertEquals(false, leftover.exists())
        }
}
