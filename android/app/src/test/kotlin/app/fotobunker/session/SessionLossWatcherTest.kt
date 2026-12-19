package app.fotobunker.session

import app.fotobunker.api.generated.model.Role
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class SessionLossWatcherTest {
    @Test
    fun `work is stopped when the session is lost, and not while it is there`() =
        runTest {
            val store = InMemorySessionStore(Session("http://localhost:1", "a", "r", UUID.randomUUID(), Role.USER))
            val accountData = FakeAccountData(store)
            SessionLossWatcher(store, accountData, backgroundScope + UnconfinedTestDispatcher(testScheduler)).start()
            assertEquals(emptyList<String>(), accountData.events)

            store.clear()

            assertEquals(listOf("stop"), accountData.events)
        }
}
