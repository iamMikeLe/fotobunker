package app.fotobunker.admin

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class AdminViewModelTest {
    private val server = MockWebServer()
    private lateinit var repository: AdminRepository
    private val users = mutableListOf("sam")
    private var forbidden = false
    private val userId = "11111111-1111-4111-8111-111111111111"

    private val removed = mutableSetOf<String>()

    private fun userJson(name: String): String {
        val bin = if (name in removed) """"2025-05-01T00:00:00Z"""" else "null"
        val deletes = if (name in removed) """"2025-05-31T00:00:00Z"""" else "null"
        return """{"id":"$userId","username":"$name","role":"user","quotaBytes":null,"createdAt":"2025-04-01T00:00:00Z",""" +
            """"disabledAt":null,"removedAt":$bin,"deletesAt":$deletes}"""
    }

    @Before
    fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (forbidden) return MockResponse().setResponseCode(403).setBody("""{"code":"forbidden","message":"Admins only"}""")
                    return when {
                        request.method == "DELETE" -> MockResponse().setBody(userJson("sam")).also { removed += "sam" }
                        request.path?.endsWith("/restore") == true -> MockResponse().setBody(userJson("sam")).also { removed -= "sam" }
                        request.method == "POST" -> MockResponse().setResponseCode(201).setBody(userJson("kim")).also { users += "kim" }
                        request.path == "/api/v1/admin/users" ->
                            MockResponse().setBody(
                                """{"users":[${users.joinToString(",") { userJson(it) }}]}""",
                            )
                        request.path == "/api/v1/admin/storage" ->
                            MockResponse().setBody(
                                """{"totalUsedBytes":1,"freeBytes":9,"users":[]}""",
                            )
                        else -> MockResponse().setBody("""{"defaultPreset":"balanced"}""")
                    }
                }
            }
        server.start()
        val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.ADMIN)
        repository = AdminRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
    }

    @After
    fun stop() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    // The repository talks to a real local server on other threads, so the state is awaited in real time.
    private suspend fun AdminViewModel.await(condition: (AdminUiState) -> Boolean): AdminUiState =
        withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MILLIS) { state.first(condition) } }

    @Test
    fun `loads the users, the server storage and the default preset`() =
        runTest {
            val state = AdminViewModel(repository).await { !it.isLoading }

            assertEquals(listOf("sam"), state.users.map { it.username })
            assertEquals(10L, state.storage?.totalBytes)
            assertEquals("balanced", state.defaultPreset)
            assertNull(state.problem)
            assertFalse(state.isLoading)
        }

    @Test
    fun `a person who is not an admin sees only the admins-only problem and no lists`() =
        runTest {
            forbidden = true

            val state = AdminViewModel(repository).await { !it.isLoading }

            assertEquals(AdminProblem.ADMINS_ONLY, state.problem)
            assertTrue(state.users.isEmpty())
            assertNull(state.storage)
            assertNull(state.defaultPreset)
            assertFalse(state.isLoading)
        }

    @Test
    fun `adding a user closes the dialog and shows the new user in the list`() =
        runTest {
            val viewModel = AdminViewModel(repository)
            viewModel.await { !it.isLoading }
            val done = CompletableDeferred<Unit>()

            viewModel.createUser("kim", "a-long-enough-password", null) { done.complete(Unit) }
            withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MILLIS) { done.await() } }

            val users = viewModel.await { it.users.size == 2 }.users.map { it.username }
            assertEquals(listOf("sam", "kim"), users)
        }

    @Test
    fun `removing a user moves them to the removed list, and restoring brings them back`() =
        runTest {
            val viewModel = AdminViewModel(repository)
            viewModel.await { !it.isLoading }
            val done = CompletableDeferred<Unit>()

            viewModel.removeUser(UUID.fromString(userId)) { done.complete(Unit) }
            withContext(Dispatchers.Default) { withTimeout(TIMEOUT_MILLIS) { done.await() } }

            val inBin = viewModel.await { it.removedUsers.size == 1 && !it.isLoading && it.busyUserIds.isEmpty() }
            assertTrue(inBin.users.isEmpty())
            assertEquals("sam", inBin.removedUsers.single().username)

            viewModel.restoreUser(UUID.fromString(userId))

            val back = viewModel.await { it.users.size == 1 && !it.isLoading && it.busyUserIds.isEmpty() }
            assertTrue(back.removedUsers.isEmpty())
        }

    @Test
    fun `a refused removal keeps the dialog open and shows the error`() =
        runTest {
            val viewModel = AdminViewModel(repository)
            viewModel.await { !it.isLoading }
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest) =
                        MockResponse().setResponseCode(409).setBody("""{"code":"conflict","message":"last admin"}""")
                }
            var done = false

            viewModel.removeUser(UUID.fromString(userId)) { done = true }
            viewModel.await { it.problem != null }

            assertFalse(done)
            assertEquals(AdminProblem.CONFLICT, viewModel.state.value.problem)
            assertEquals(1, viewModel.state.value.users.size)
        }

    @Test
    fun `a failed restore is told at the user and not at the top`() =
        runTest {
            removed += "sam"
            val viewModel = AdminViewModel(repository)
            viewModel.await { it.removedUsers.size == 1 && !it.isLoading }
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest) =
                        MockResponse().setResponseCode(409).setBody("""{"code":"conflict","message":"too late"}""")
                }

            viewModel.restoreUser(UUID.fromString(userId))
            val state = viewModel.await { it.restoreFailure != null && it.busyUserIds.isEmpty() }

            assertEquals(RestoreFailure(UUID.fromString(userId), overdue = true), state.restoreFailure)
            assertNull(state.problem)
            assertEquals(1, state.removedUsers.size)
            assertTrue(state.busyUserIds.isEmpty())
        }

    @Test
    fun `a restore that does not get through is told at the card and at the top`() =
        runTest {
            removed += "sam"
            val viewModel = AdminViewModel(repository)
            viewModel.await { it.removedUsers.size == 1 && !it.isLoading }
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest) = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)
                }

            viewModel.restoreUser(UUID.fromString(userId))
            val state = viewModel.await { it.restoreFailure != null && it.busyUserIds.isEmpty() }

            assertEquals(false, state.restoreFailure?.overdue)
            assertTrue(state.unreachable)
        }

    @Test
    fun `the user stays busy until the list has been read again`() =
        runTest {
            val viewModel = AdminViewModel(repository)
            viewModel.await { !it.isLoading }
            val listings = AtomicInteger()
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        when {
                            request.method == "DELETE" -> MockResponse().setBody(userJson("sam"))
                            request.path == "/api/v1/admin/users" ->
                                MockResponse()
                                    .setBody("""{"users":[]}""")
                                    .setBodyDelay(400, TimeUnit.MILLISECONDS)
                                    .also { listings.incrementAndGet() }
                            else -> MockResponse().setBody("""{"totalUsedBytes":1,"freeBytes":9,"users":[]}""")
                        }
                }

            viewModel.removeUser(UUID.fromString(userId)) {}
            viewModel.await { listings.get() == 1 }

            // The removal has been answered and the list is still on its way: the user is still busy.
            assertTrue(UUID.fromString(userId) in viewModel.state.value.busyUserIds)
            viewModel.await { it.busyUserIds.isEmpty() }
        }

    @Test
    fun `a second tap while a removal is on its way sends nothing`() =
        runTest {
            val viewModel = AdminViewModel(repository)
            viewModel.await { !it.isLoading }
            val removals = AtomicInteger()
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        if (request.method == "DELETE") removals.incrementAndGet()
                        return MockResponse().setBody(userJson("sam")).setBodyDelay(300, TimeUnit.MILLISECONDS)
                    }
                }

            viewModel.removeUser(UUID.fromString(userId)) {}
            viewModel.removeUser(UUID.fromString(userId)) {}
            viewModel.await { UUID.fromString(userId) in it.busyUserIds }
            viewModel.await { it.busyUserIds.isEmpty() }

            assertEquals(1, removals.get())
        }

    @Test
    fun `knows the signed-in admin so the screen can hide their own Remove`() =
        runTest {
            val viewModel = AdminViewModel(repository)

            val state = viewModel.await { !it.isLoading }

            assertTrue(state.currentUserId != null)
        }

    @Test
    fun `a refused change keeps the lists and names the problem`() =
        runTest {
            val viewModel = AdminViewModel(repository)
            viewModel.await { !it.isLoading }
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest) =
                        MockResponse().setResponseCode(409).setBody("""{"code":"conflict","message":"taken"}""")
                }
            var done = false

            viewModel.createUser("sam", "a-long-enough-password", null) { done = true }
            viewModel.await { it.problem != null }

            assertFalse(done)
            assertEquals(AdminProblem.CONFLICT, viewModel.state.value.problem)
            assertEquals(
                listOf("sam"),
                viewModel.state.value.users
                    .map { it.username },
            )
        }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
    }
}
