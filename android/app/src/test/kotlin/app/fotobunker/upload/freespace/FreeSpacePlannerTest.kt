package app.fotobunker.upload.freespace

import app.fotobunker.upload.ByteSource
import app.fotobunker.upload.FakeUploadDao
import app.fotobunker.upload.MediaAccess
import app.fotobunker.upload.MediaKind
import app.fotobunker.upload.Sha256Hasher
import app.fotobunker.upload.SourceUnavailableException
import app.fotobunker.upload.UploadItem
import app.fotobunker.upload.UploadStatus
import app.fotobunker.upload.UploadUnavailable
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class FreeSpacePlannerTest {
    private val dao = FakeUploadDao()

    /** What is on the phone, by address. */
    private val phone = mutableMapOf<String, ByteArray>()

    /** The checksums the server has. */
    private val server = mutableSetOf<String>()
    private var serverDown = false

    private val media =
        object : MediaAccess {
            override fun describe(uri: String) = error("not used")

            override fun inspect(
                uri: String,
                kind: MediaKind,
            ) = error("not used")

            override fun open(uri: String): ByteSource {
                val bytes = phone[uri] ?: throw SourceUnavailableException("gone")
                return object : ByteSource {
                    override val length = bytes.size.toLong()

                    override fun open(offset: Long): InputStream = ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
                }
            }
        }

    private val planner =
        FreeSpacePlanner(dao, media) { sha256 ->
            if (serverDown) throw UploadUnavailable("down", null)
            sha256.takeIf { it in server }?.let { "media-$it" }
        }

    private fun hashOf(bytes: ByteArray) = Sha256Hasher.hex(ByteArrayInputStream(bytes))

    /** A finished upload whose file is still on the phone and known to the server. */
    private suspend fun uploaded(
        name: String,
        status: UploadStatus = UploadStatus.DONE,
        uri: String = "content://media/external/images/media/$name",
        content: String = "photo $name",
    ): UploadItem {
        val bytes = content.toByteArray()
        phone[uri] = bytes
        server += hashOf(bytes)
        val id =
            dao.insert(
                UploadItem(
                    sourceUri = uri,
                    displayName = name,
                    kind = MediaKind.PHOTO,
                    mime = "image/jpeg",
                    originalBytes = bytes.size.toLong(),
                    status = status,
                    sha256 = hashOf(bytes),
                ),
            )
        return checkNotNull(dao.get(id))
    }

    private suspend fun check() = planner.check()

    @Test
    fun finishedItemsThatAreStillTheUploadedFileAreOffered() =
        runTest {
            uploaded("1")
            uploaded("2", status = UploadStatus.DUPLICATE)

            val ready = check() as FreeSpaceCheck.Ready

            assertEquals(listOf("1", "2"), ready.items.map { it.displayName })
            assertEquals(ready.items.sumOf { it.originalBytes }, ready.bytes)
            assertEquals(0, ready.skipped)
        }

    @Test
    fun itemsThatAreNotFinishedAreNeverOffered() =
        runTest {
            for (status in listOf(
                UploadStatus.QUEUED,
                UploadStatus.HASHING,
                UploadStatus.OPTIMISING,
                UploadStatus.UPLOADING,
                UploadStatus.FAILED,
            )) {
                uploaded(status.name, status = status)
            }

            assertEquals(FreeSpaceCheck.NothingToFree(0), check())
        }

    @Test
    fun filesFromThePhotoPickerAreNeverOffered() =
        runTest {
            uploaded("picked", uri = "content://media/picker/0/com.android.providers.media.photopicker/media/42")
            uploaded("document", uri = "content://com.android.providers.media.documents/document/image%3A7")

            assertEquals(FreeSpaceCheck.NothingToFree(0), check())
        }

    @Test
    fun anItemThatWasAlreadyRemovedIsNotOfferedAgain() =
        runTest {
            val item = uploaded("1")
            dao.markPhoneCopyRemoved(item.id)

            assertEquals(FreeSpaceCheck.NothingToFree(0), check())
        }

    @Test
    fun aFileWhoseSizeChangedSinceTheUploadIsLeftAlone() =
        runTest {
            val item = uploaded("1")
            phone[item.sourceUri] = "edited and longer".toByteArray()
            uploaded("2")

            val ready = check() as FreeSpaceCheck.Ready

            assertEquals(listOf("2"), ready.items.map { it.displayName })
            assertEquals(1, ready.skipped)
        }

    @Test
    fun aFileWithTheSameSizeButOtherContentIsLeftAlone() =
        runTest {
            val item = uploaded("1", content = "aaaa")
            phone[item.sourceUri] = "bbbb".toByteArray()

            assertEquals(FreeSpaceCheck.NothingToFree(1), check())
        }

    @Test
    fun aFileThatIsGoneFromThePhoneIsSkipped() =
        runTest {
            val item = uploaded("1")
            phone.remove(item.sourceUri)

            assertEquals(FreeSpaceCheck.NothingToFree(1), check())
        }

    @Test
    fun anItemTheServerNoLongerHasIsLeftAlone() =
        runTest {
            val gone = uploaded("1")
            server.remove(gone.sha256)
            uploaded("2")

            val ready = check() as FreeSpaceCheck.Ready

            assertEquals(listOf("2"), ready.items.map { it.displayName })
            assertEquals(1, ready.skipped)
        }

    @Test
    fun whenTheServerCannotBeReachedNothingIsOffered() =
        runTest {
            uploaded("1")
            serverDown = true

            assertTrue(check() is FreeSpaceCheck.ServerUnavailable)
        }

    @Test
    fun anItemWithoutAChecksumIsNeverOffered() =
        runTest {
            val item = uploaded("1")
            dao.update(item.copy(sha256 = null))

            assertEquals(FreeSpaceCheck.NothingToFree(0), check())
        }
}
