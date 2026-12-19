package app.fotobunker.upload

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.fotobunker.database.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

// Instrumented tests run on dex, which does not allow spaces in names, so these are camelCase.
class UploadDaoTest {
    private lateinit var database: AppDatabase
    private lateinit var dao: UploadDao

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        dao = database.uploadDao()
    }

    @After
    fun close() = database.close()

    private fun item(
        name: String,
        kind: MediaKind = MediaKind.PHOTO,
        status: UploadStatus = UploadStatus.QUEUED,
    ) = UploadItem(
        sourceUri = "content://media/$name",
        displayName = name,
        kind = kind,
        mime = "image/jpeg",
        originalBytes = 10,
        status = status,
    )

    @Test
    fun itemsComeBackWithTheirStateAndTheNextWaitingItemIsTheOldest() =
        runBlocking {
            dao.insert(item("done.jpg", status = UploadStatus.DONE))
            dao.insert(item("first.jpg"))
            dao.insert(item("second.jpg"))

            assertEquals("first.jpg", dao.next(includeVideos = true, excludedIds = emptyList())?.displayName)
            assertEquals(3, dao.observeVisible(50).first().size)
            assertEquals(2, dao.waitingCount())
        }

    @Test
    fun theNextWaitingItemSkipsTheOnesLeftOut() =
        runBlocking {
            val first = dao.insert(item("first.jpg"))
            dao.insert(item("second.jpg"))

            assertEquals("second.jpg", dao.next(includeVideos = true, excludedIds = listOf(first))?.displayName)
        }

    @Test
    fun theSameSourceIsQueuedOnce() =
        runBlocking {
            assertEquals(1L, dao.insert(item("a.jpg")))
            assertEquals(-1L, dao.insert(item("a.jpg")))
            assertEquals(1, dao.observeVisible(50).first().size)
        }

    @Test
    fun videosAreSkippedWhenTheyMayNotRun() =
        runBlocking {
            dao.insert(item("clip.mp4", kind = MediaKind.VIDEO))
            assertNull(dao.next(includeVideos = false, excludedIds = emptyList()))
            assertEquals(0, dao.waitingPhotoCount())
            assertEquals("clip.mp4", dao.next(includeVideos = true, excludedIds = emptyList())?.displayName)
        }

    @Test
    fun failedItemsAreNotPickedUpUntilTheyAreRetried() =
        runBlocking {
            dao.insert(item("bad.jpg", status = UploadStatus.FAILED))
            assertNull(dao.next(includeVideos = true, excludedIds = emptyList()))

            dao.retryAllFailed()

            assertEquals(UploadStatus.QUEUED, dao.next(includeVideos = true, excludedIds = emptyList())?.status)
        }

    @Test
    fun itemsInterruptedByARestartAreQueuedAgainAndFinishedOnesCanBeCleared() =
        runBlocking {
            dao.insert(item("a.jpg", status = UploadStatus.UPLOADING))
            dao.insert(item("b.jpg", status = UploadStatus.DONE))
            dao.insert(item("c.jpg", status = UploadStatus.DUPLICATE))

            dao.requeueInterrupted()
            dao.clearFinished()

            val remaining = dao.observeVisible(50).first()
            assertEquals(listOf("a.jpg"), remaining.map { it.displayName })
            assertEquals(UploadStatus.QUEUED, remaining.single().status)
        }

    @Test
    fun theListKeepsEveryUnfinishedItemAndOnlyTheNewestFinishedOnes() =
        runBlocking {
            dao.insert(item("old-done.jpg", status = UploadStatus.DONE))
            dao.insert(item("failed.jpg", status = UploadStatus.FAILED))
            dao.insert(item("new-done.jpg", status = UploadStatus.DONE))
            dao.insert(item("waiting.jpg"))

            val visible = dao.observeVisible(1).first().map { it.displayName }

            assertEquals(listOf("waiting.jpg", "new-done.jpg", "failed.jpg"), visible)
            assertEquals(2, dao.observeFinishedCount().first())
            assertEquals(4, dao.observeTotalCount().first())
        }

    @Test
    fun aBatchIsInsertedAtOnceAndKnownSourcesAreSkipped() =
        runBlocking {
            dao.insert(item("a.jpg"))

            val ids = dao.insertAll(listOf(item("a.jpg"), item("b.jpg"), item("c.jpg")))

            assertEquals(listOf(-1L), ids.filter { it == -1L })
            assertEquals(3, dao.observeTotalCount().first())
        }

    @Test
    fun retryingFailedItemsForgetsTheirHashes() =
        runBlocking {
            dao.insert(
                item("bad.jpg", status = UploadStatus.FAILED).copy(sha256 = "aa", uploadSha256 = "bb", optimisedBytes = 5, uploadUrl = "u"),
            )

            dao.retryAllFailed()

            val retried = dao.next(includeVideos = true, excludedIds = emptyList())
            assertNull(retried?.sha256)
            assertNull(retried?.uploadSha256)
            assertNull(retried?.optimisedBytes)
            assertNull(retried?.uploadUrl)
        }
}
