package app.fotobunker.upload

import app.fotobunker.api.generated.model.Role
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class CameraBackupRunTest {
    private val session = Session("http://localhost:1", "a", "r", UUID.randomUUID(), Role.USER)
    private val settings = FakeSettings(UploadSettings(autoBackup = true))
    private val sessions = InMemorySessionStore(session)
    private val queueLock = UploadQueueLock()
    private var scans = 0

    private fun run() = CameraBackupRun(settings, sessions, queueLock) { ++scans }

    @Test
    fun `a scan runs while backup is on and someone is signed in`() =
        runTest {
            assertEquals(1, run().run())
            assertEquals(1, scans)
        }

    @Test
    fun `a scan that gets the guard after an account change adds nothing`() =
        runTest {
            val release = CompletableDeferred<Unit>()
            val held = CompletableDeferred<Unit>()
            launch {
                queueLock.hold {
                    held.complete(Unit)
                    release.await()
                    settings.resetBackup()
                }
            }
            held.await()

            val result = async { run().run() }
            yield()
            release.complete(Unit)

            assertNull(result.await())
            assertEquals(0, scans)
        }

    @Test
    fun `nothing is scanned when signed out`() =
        runTest {
            sessions.clear()

            assertNull(run().run())
            assertEquals(0, scans)
        }
}
