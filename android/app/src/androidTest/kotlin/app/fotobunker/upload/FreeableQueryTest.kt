package app.fotobunker.upload

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.fotobunker.database.AppDatabase
import app.fotobunker.upload.freespace.isFreeable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Instrumented tests run on dex, which does not allow spaces in names, so these are camelCase.
class FreeableQueryTest {
    private lateinit var database: AppDatabase
    private lateinit var dao: UploadDao

    @Before
    fun open() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        dao = database.uploadDao()
    }

    @After
    fun close() = database.close()

    @Test
    fun theQueryAndTheKotlinRuleAgreeOnEveryCombination() =
        runBlocking {
            val uris =
                listOf(
                    "content://media/external/images/media/1",
                    "content://media/external_primary/video/media/2",
                    "content://media/picker/0/com.android.providers.media.photopicker/media/3",
                    "content://com.android.providers.media.documents/document/image%3A4",
                )
            var n = 0
            for (status in UploadStatus.entries) {
                for (uri in uris) {
                    for (removed in listOf(false, true)) {
                        for (trashed in listOf(false, true)) {
                            for (hash in listOf("abc", null)) {
                                dao.insert(
                                    UploadItem(
                                        sourceUri = "$uri#${n++}",
                                        displayName = "f",
                                        kind = MediaKind.PHOTO,
                                        mime = "image/jpeg",
                                        originalBytes = 10,
                                        status = status,
                                        sha256 = hash,
                                        phoneCopyRemoved = removed,
                                        phoneCopyTrashed = trashed,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            val all = (1L..n).mapNotNull { dao.get(it) }
            val expected = all.filter { it.isFreeable() }.map { it.id }

            assertTrue(expected.isNotEmpty())
            assertEquals(expected, dao.freeable().map { it.id })
            assertEquals(expected.size, dao.observeFreeable().first().count)
            assertEquals(expected.size * 10L, dao.observeFreeable().first().bytes)
        }
}
