package app.fotobunker.upload

import app.fotobunker.api.generated.model.Role
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import app.fotobunker.session.account
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class UploadItemRunTest {
    private val session = Session("http://localhost:1", "a", "r", UUID.randomUUID(), Role.USER)
    private val sessions = InMemorySessionStore(session)
    private val guard = UploadItemGuard()
    private val processed = mutableListOf<UploadItem>()
    private val item =
        UploadItem(sourceUri = "content://a", displayName = "a.jpg", kind = MediaKind.PHOTO, mime = "image/jpeg", originalBytes = 1)

    private fun run() =
        UploadItemRun(sessions, guard) { it, _ ->
            processed += it
            ProcessOutcome.Finished
        }

    @Test
    fun `an item is processed for the account the worker started with`() =
        runTest {
            assertEquals(ProcessOutcome.Finished, run().run(session.account, item))
            assertEquals(listOf(item), processed)
        }

    @Test
    fun `an item is not processed when the account changed while waiting for the guard`() =
        runTest {
            val busy = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            launch {
                guard.hold {
                    busy.complete(Unit)
                    release.await()
                }
            }
            busy.await()

            val outcome = async { run().run(session.account, item) }
            yield()
            sessions.save(session.copy(userId = UUID.randomUUID()))
            release.complete(Unit)

            assertNull(outcome.await())
            assertEquals(emptyList<UploadItem>(), processed)
        }
}
