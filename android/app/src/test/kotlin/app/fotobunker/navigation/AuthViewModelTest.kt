package app.fotobunker.navigation

import app.fotobunker.api.generated.model.Role
import app.fotobunker.library.ThumbnailCache
import app.fotobunker.session.Session
import app.fotobunker.session.SessionRepository
import app.fotobunker.session.SignInResult
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okio.FileSystem
import okio.Path
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    private class FakeSessions(
        initial: Session?,
    ) : SessionRepository {
        val state = MutableStateFlow(initial)
        override val session: Flow<Session?> = state

        override suspend fun signIn(
            serverAddress: String,
            username: String,
            password: String,
        ): SignInResult = SignInResult.Success

        override suspend fun signOut() {
            state.value = null
        }
    }

    /** Counts the clears; a clear can be made to fail the way a disk error would. */
    private class FakeDiskCache : DiskCache {
        val clears = AtomicInteger()
        var failing = false

        override fun clear() {
            clears.incrementAndGet()
            if (failing) throw IOException("disk error")
        }

        override val size: Long get() = 0
        override val maxSize: Long get() = 0
        override val directory: Path get() = error("not used")
        override val fileSystem: FileSystem get() = error("not used")

        override fun openSnapshot(key: String): DiskCache.Snapshot? = null

        override fun openEditor(key: String): DiskCache.Editor? = null

        override fun remove(key: String) = false

        override fun shutdown() = Unit
    }

    private val memoryClears = AtomicInteger()
    private val memoryCache =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MemoryCache::class.java)) { _, method, _ ->
            if (method.name == "clear") memoryClears.incrementAndGet()
            null
        } as MemoryCache

    private val session = Session("http://localhost:3000", "access", "refresh", UUID.randomUUID(), Role.USER)
    private val disk = FakeDiskCache()
    private val sessions = FakeSessions(session)
    private lateinit var viewModel: AuthViewModel

    @Before
    fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val imageLoader =
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ImageLoader::class.java)) { _, method, _ ->
                when (method.name) {
                    "getDiskCache" -> disk
                    "getMemoryCache" -> memoryCache
                    else -> null
                }
            } as ImageLoader
        viewModel = AuthViewModel(sessions, ThumbnailCache(imageLoader))
    }

    @After
    fun stop() {
        Dispatchers.resetMain()
    }

    // The disk clear runs on the IO dispatcher, so this waits in real time. The memory clear runs at once.
    private suspend fun awaitClears(count: Int) =
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                while (disk.clears.get() < count) {
                    ensureActive()
                    Thread.sleep(10)
                }
            }
        }

    private suspend fun awaitState(expected: AuthState) =
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                viewModel.authState.first {
                    it ==
                        expected
                }
            }
        }

    @Test
    fun `the thumbnail cache is cleared when the session ends and not while signed in`() =
        runTest {
            backgroundScope.launch { viewModel.authState.collect {} }
            awaitState(AuthState.SignedIn)
            assertEquals(0, memoryClears.get())

            viewModel.signOut()
            awaitState(AuthState.SignedOut)
            awaitClears(1)

            assertEquals(1, memoryClears.get())
            assertEquals(1, disk.clears.get())
        }

    @Test
    fun `a session lost to a failed refresh also clears the cache`() =
        runTest {
            backgroundScope.launch { viewModel.authState.collect {} }

            sessions.state.value = null
            awaitState(AuthState.SignedOut)
            awaitClears(1)

            assertEquals(1, disk.clears.get())
        }

    @Test
    fun `a failed clear still ends signed out and the next sign out is handled too`() =
        runTest {
            disk.failing = true
            backgroundScope.launch { viewModel.authState.collect {} }

            viewModel.signOut()
            awaitState(AuthState.SignedOut)
            awaitClears(1)
            sessions.state.value = session
            awaitState(AuthState.SignedIn)
            viewModel.signOut()
            awaitState(AuthState.SignedOut)
            awaitClears(2)

            assertEquals(2, disk.clears.get())
        }
}
