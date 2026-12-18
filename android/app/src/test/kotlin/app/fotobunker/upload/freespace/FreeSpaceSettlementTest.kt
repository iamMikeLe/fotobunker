package app.fotobunker.upload.freespace

import app.fotobunker.upload.FakeUploadDao
import app.fotobunker.upload.MediaKind
import app.fotobunker.upload.UploadItem
import app.fotobunker.upload.UploadStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeSpaceSettlementTest {
    private val dao = FakeUploadDao()
    private val onPhone = mutableSetOf<String>()
    private val trashed = mutableSetOf<String>()
    private val invisible = mutableSetOf<String>()
    private val settlement =
        FreeSpaceSettlement(dao) {
            when (it) {
                in invisible -> PhoneFileState.UNKNOWN
                in onPhone -> PhoneFileState.PRESENT
                in trashed -> PhoneFileState.TRASHED
                else -> PhoneFileState.GONE
            }
        }

    private suspend fun offered(
        name: String,
        bytes: Long,
    ): UploadItem {
        val uri = "content://media/external/images/media/$name"
        onPhone += uri
        val id =
            dao.insert(
                UploadItem(
                    sourceUri = uri,
                    displayName = name,
                    kind = MediaKind.PHOTO,
                    mime = "image/jpeg",
                    originalBytes = bytes,
                    status = UploadStatus.DONE,
                    sha256 = "hash-$name",
                ),
            )
        return checkNotNull(dao.get(id))
    }

    @Test
    fun theFreedSpaceIsTheSizeOfWhatIsReallyGone() =
        runTest {
            val first = offered("1", 1_000)
            val second = offered("2", 2_500)
            onPhone -= first.sourceUri
            onPhone -= second.sourceUri

            val freed = settlement.settle(listOf(first, second))

            assertEquals(FreedSpace(removed = 2, bytes = 3_500, kept = 0), freed)
            assertTrue(dao.items.all { it.phoneCopyRemoved })
        }

    @Test
    fun anItemThatIsStillOnThePhoneIsNotCountedOrMarked() =
        runTest {
            val gone = offered("1", 1_000)
            val kept = offered("2", 2_500)
            onPhone -= gone.sourceUri

            val freed = settlement.settle(listOf(gone, kept))

            assertEquals(FreedSpace(removed = 1, bytes = 1_000, kept = 1), freed)
            assertTrue(checkNotNull(dao.get(gone.id)).phoneCopyRemoved)
            assertFalse(checkNotNull(dao.get(kept.id)).phoneCopyRemoved)
        }

    @Test
    fun aCancelledPromptFreesNothing() =
        runTest {
            val item = offered("1", 1_000)

            assertEquals(FreedSpace(removed = 0, bytes = 0, kept = 1), settlement.settle(listOf(item)))
            assertFalse(checkNotNull(dao.get(item.id)).phoneCopyRemoved)
        }

    @Test
    fun aTrashedFileCountsAsFreedButIsMarkedSeparatelySoARestoredOneCanBeSeenAgain() =
        runTest {
            val item = offered("1", 1_000)
            onPhone -= item.sourceUri
            trashed += item.sourceUri

            assertEquals(FreedSpace(removed = 1, bytes = 1_000, kept = 0), settlement.settle(listOf(item)))

            val stored = checkNotNull(dao.get(item.id))
            assertTrue(stored.phoneCopyTrashed)
            assertFalse(stored.phoneCopyRemoved)
        }

    @Test
    fun aFileTheAppCannotSeeAfterThePromptIsNotCountedOrMarked() =
        runTest {
            val item = offered("1", 1_000)
            onPhone -= item.sourceUri
            invisible += item.sourceUri

            assertEquals(FreedSpace(removed = 0, bytes = 0, kept = 1), settlement.settle(listOf(item)))
            val stored = checkNotNull(dao.get(item.id))
            assertFalse(stored.phoneCopyRemoved)
            assertFalse(stored.phoneCopyTrashed)
        }
}
