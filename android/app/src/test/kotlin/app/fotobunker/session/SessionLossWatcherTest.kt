package app.fotobunker.session

import app.fotobunker.api.generated.model.Role
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class SessionLossWatcherTest {
    private val session = Session("http://localhost:1", "a", "r", UUID.randomUUID(), Role.USER)

    private fun TestScope.watch(
        store: SessionStore,
        accountData: AccountData,
    ) = SessionLossWatcher(store, accountData, backgroundScope + UnconfinedTestDispatcher(testScheduler)).start()

    @Test
    fun `work resumes while a session is there and stops when it is lost`() =
        runTest {
            val store = InMemorySessionStore(session)
            val accountData = FakeAccountData(store)
            watch(store, accountData)
            assertEquals(listOf("resume"), accountData.events)

            store.clear()

            assertEquals(listOf("resume", "stop"), accountData.events)
        }

    @Test
    fun `a session that appears after none resumes the work`() =
        runTest {
            val store = InMemorySessionStore()
            val accountData = FakeAccountData(store)
            watch(store, accountData)

            store.save(session)

            assertEquals(listOf("stop", "resume"), accountData.events)
        }

    @Test
    fun `a resume that fails is tried again later and does not end the app`() =
        runTest {
            val store = InMemorySessionStore(session)
            val accountData = FakeAccountData(store).also { it.resumeFailures = 1 }
            watch(store, accountData)
            assertEquals(emptyList<String>(), accountData.events)

            advanceTimeBy(60_000)

            assertEquals(listOf("resume"), accountData.events)
        }

    @Test
    fun `a session flow that ends after a read error is watched again`() =
        runTest {
            val reads = mutableListOf<Session?>(null, session)
            val ending =
                object : SessionStore by InMemorySessionStore() {
                    override val session: Flow<Session?> = flow { emit(reads.removeFirst()) }
                }
            val accountData = FakeAccountData(ending)

            watch(ending, accountData)
            advanceTimeBy(60_000)

            assertEquals(listOf("stop", "resume"), accountData.events)
        }
}
