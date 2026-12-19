package app.fotobunker.upload

import app.fotobunker.api.generated.model.Role
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class UploadQueueTest {
    private val dao = FakeUploadDao()
    private val picked = "content://media/picker/0/com.android.providers.media.photopicker/media/1000012345"
    private val original = "content://media/external/images/media/42"
    private var originals = mapOf<String, String>()

    private val media =
        object : MediaAccess {
            override fun resolvePicked(uri: String): String = originals[uri] ?: uri

            override fun describe(uri: String) =
                when (uri) {
                    original -> MediaDescription("IMG_20260101_101010.jpg", "image/jpeg", 2_000)
                    else -> MediaDescription("1000012345.jpg", "image/jpeg", 2_000)
                }

            override fun open(uri: String) = error("not used")

            override fun inspect(
                uri: String,
                kind: MediaKind,
            ) = error("not used")
        }

    private val account = Session("http://localhost:1", "a", "r", UUID.randomUUID(), Role.USER)
    private val sessions = InMemorySessionStore(account)
    private val queueLock = UploadQueueLock()

    private fun queue() = UploadQueue(dao, media, sessions, queueLock, now = { 10 })

    @Test
    fun `picked files are not queued when another account signed in while they were read`() =
        runTest {
            val other = account.copy(userId = UUID.randomUUID())
            val switching =
                object : MediaAccess by media {
                    override fun describe(uri: String): MediaDescription {
                        runBlocking { sessions.save(other) }
                        return media.describe(uri)
                    }
                }

            val added = UploadQueue(dao, switching, sessions, queueLock, now = { 10 }).enqueue(listOf(picked))

            assertEquals(0, added)
            assertEquals(emptyList<UploadItem>(), dao.items)
        }

    @Test
    fun `a pick is queued while an item is being processed`() =
        runTest {
            val itemGuard = UploadItemGuard()
            val release = CompletableDeferred<Unit>()
            val busy = CompletableDeferred<Unit>()
            launch {
                itemGuard.hold {
                    busy.complete(Unit)
                    release.await()
                }
            }
            busy.await()

            val added = queue().enqueue(listOf(picked))
            release.complete(Unit)

            assertEquals(1, added)
        }

    @Test
    fun `a pick that gets the lock after an account change adds nothing`() =
        runTest {
            val held = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            launch {
                queueLock.hold {
                    held.complete(Unit)
                    release.await()
                }
            }
            held.await()

            val added = async { queue().enqueue(listOf(picked)) }
            yield()
            sessions.save(account.copy(userId = UUID.randomUUID()))
            release.complete(Unit)

            assertEquals(0, added.await())
        }

    @Test
    fun `nothing is queued when nobody is signed in`() =
        runTest {
            sessions.clear()

            assertEquals(0, queue().enqueue(listOf(picked)))
        }

    @Test
    fun `a picked file found in the media store is queued from the original with its real name`() =
        runTest {
            originals = mapOf(picked to original)

            queue().enqueue(listOf(picked))

            val item = dao.items.single()
            assertEquals(original, item.sourceUri)
            assertEquals("IMG_20260101_101010.jpg", item.displayName)
        }

    @Test
    fun `a picked file with no original is queued as the picked copy`() =
        runTest {
            queue().enqueue(listOf(picked))

            assertEquals(picked, dao.items.single().sourceUri)
        }

    @Test
    fun `a picked file that auto-backup already queued is not queued twice`() =
        runTest {
            originals = mapOf(picked to original)
            queue().enqueueDescribed(listOf(QueuedCandidate(original, media.describe(original))))

            val added = queue().enqueue(listOf(picked))

            assertEquals(0, added)
            assertEquals(1, dao.items.size)
        }
}
