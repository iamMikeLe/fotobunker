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

            assertEquals("first.jpg", dao.next(includeVideos = true)?.displayName)
            assertEquals(3, dao.observeAll().first().size)
            assertEquals(2, dao.waitingCount())
        }

    @Test
    fun theSameSourceIsQueuedOnce() =
        runBlocking {
            assertEquals(1L, dao.insert(item("a.jpg")))
            assertEquals(-1L, dao.insert(item("a.jpg")))
            assertEquals(1, dao.observeAll().first().size)
        }

    @Test
    fun videosAreSkippedWhenTheyMayNotRun() =
        runBlocking {
            dao.insert(item("clip.mp4", kind = MediaKind.VIDEO))
            assertNull(dao.next(includeVideos = false))
            assertEquals(0, dao.waitingPhotoCount())
            assertEquals("clip.mp4", dao.next(includeVideos = true)?.displayName)
        }

    @Test
    fun failedItemsAreNotPickedUpUntilTheyAreRetried() =
        runBlocking {
            dao.insert(item("bad.jpg", status = UploadStatus.FAILED))
            assertNull(dao.next(includeVideos = true))

            dao.retryAllFailed()

            assertEquals(UploadStatus.QUEUED, dao.next(includeVideos = true)?.status)
        }

    @Test
    fun itemsInterruptedByARestartAreQueuedAgainAndFinishedOnesCanBeCleared() =
        runBlocking {
            dao.insert(item("a.jpg", status = UploadStatus.UPLOADING))
            dao.insert(item("b.jpg", status = UploadStatus.DONE))
            dao.insert(item("c.jpg", status = UploadStatus.DUPLICATE))

            dao.requeueInterrupted()
            dao.clearFinished()

            val remaining = dao.observeAll().first()
            assertEquals(listOf("a.jpg"), remaining.map { it.displayName })
            assertEquals(UploadStatus.QUEUED, remaining.single().status)
        }
}
