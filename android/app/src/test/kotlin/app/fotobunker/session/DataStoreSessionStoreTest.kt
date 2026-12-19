package app.fotobunker.session

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import app.fotobunker.api.generated.model.Role
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.UUID

class DataStoreSessionStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    // Stands in for the Keystore, which only exists on a device: reverses the bytes.
    private class ReversingCipher : SessionCipher {
        override fun encrypt(plain: ByteArray) = plain.reversedArray()

        override fun decrypt(encrypted: ByteArray) = encrypted.reversedArray()
    }

    private val scopes = mutableListOf<CoroutineScope>()
    private lateinit var file: File
    private val session = Session("https://example.com", "access-secret", "refresh-secret", UUID.randomUUID(), Role.ADMIN)

    @Before
    fun setUp() {
        file = File(folder.root, "session.preferences_pb")
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
    }

    // Opens the file like an app start would. DataStore allows one open instance per file, so a restart closes the old one.
    private suspend fun openStore(cipher: SessionCipher = ReversingCipher()): DataStoreSessionStore {
        scopes.forEach { it.coroutineContext.job.cancelAndJoin() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return DataStoreSessionStore(PreferenceDataStoreFactory.create(scope = scope) { file }, cipher)
    }

    @Test
    fun `the session survives a restart and sign out clears it`() =
        runTest {
            openStore().save(session)

            val reopened = openStore()
            assertEquals(session, reopened.current())

            reopened.clear()
            assertNull(openStore().current())
        }

    @Test
    fun `tokens are not written in plain text`() =
        runTest {
            openStore(
                object : SessionCipher {
                    override fun encrypt(plain: ByteArray) = ByteArray(plain.size) { (plain[it].toInt() xor 0x5a).toByte() }

                    override fun decrypt(encrypted: ByteArray) = encrypted
                },
            ).save(session)

            assertFalse(file.readText(Charsets.ISO_8859_1).contains("refresh-secret"))
        }

    @Test
    fun `replace if current changes the session only while it is the expected one`() =
        runTest {
            val store = openStore()
            store.save(session)
            val renewed = session.copy(accessToken = "access-new")

            assertEquals(true, store.replaceIfCurrent(session, renewed))
            assertEquals(renewed, openStore().current())

            // A stale caller, holding the old session, changes nothing.
            assertEquals(false, store.replaceIfCurrent(session, null))
            assertEquals(renewed, store.current())
        }

    @Test
    fun `replace if current with no session signs out when it is current`() =
        runTest {
            val store = openStore()
            store.save(session)

            assertEquals(true, store.replaceIfCurrent(session, null))

            assertNull(openStore().current())
        }

    @Test
    fun `a failed first read is not remembered as no session`() =
        runTest {
            openStore().save(session)
            scopes.forEach { it.coroutineContext.job.cancelAndJoin() }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
            val real = PreferenceDataStoreFactory.create(scope = scope) { file }
            var failing = true
            val flaky =
                object : DataStore<Preferences> by real {
                    override val data =
                        flow {
                            if (failing) throw IOException("read failed")
                            emitAll(real.data)
                        }
                }
            val store = DataStoreSessionStore(flaky, ReversingCipher())

            assertNull(store.current())
            failing = false

            assertEquals(session, store.current())
        }

    @Test
    fun `a value that cannot be decrypted counts as signed out`() =
        runTest {
            openStore().save(session)
            val failing =
                object : SessionCipher {
                    override fun encrypt(plain: ByteArray) = plain

                    override fun decrypt(encrypted: ByteArray): ByteArray = throw java.security.GeneralSecurityException("key lost")
                }

            assertNull(openStore(failing).current())
        }

    @Test
    fun `a lost or invalidated key counts as signed out and is dropped`() =
        runTest {
            openStore().save(session)
            var discarded = false
            val broken =
                object : SessionCipher {
                    override fun encrypt(plain: ByteArray) = plain

                    override fun decrypt(encrypted: ByteArray): ByteArray = throw javax.crypto.AEADBadTagException("wrong key")

                    override fun discardKey() {
                        discarded = true
                    }
                }

            assertNull(openStore(broken).current())
            assertEquals(true, discarded)
        }

    @Test
    fun `current reads the saved session without decrypting again`() =
        runTest {
            var decrypts = 0
            val counting =
                object : SessionCipher {
                    override fun encrypt(plain: ByteArray) = plain

                    override fun decrypt(encrypted: ByteArray): ByteArray {
                        decrypts++
                        return encrypted
                    }
                }
            val store = openStore(counting)
            store.save(session)

            repeat(3) { assertEquals(session, store.current()) }

            assertEquals(0, decrypts)
        }

    @Test
    fun `another keystore error is signed out for that read only and keeps the key`() =
        runTest {
            openStore().save(session)
            var discarded = false
            val flaky =
                object : SessionCipher {
                    override fun encrypt(plain: ByteArray) = plain

                    override fun decrypt(encrypted: ByteArray): ByteArray = throw java.security.ProviderException("busy")

                    override fun discardKey() {
                        discarded = true
                    }
                }

            assertNull(openStore(flaky).current())
            assertFalse(discarded)
        }

    @Test
    fun `a slow first read cannot overwrite a session saved meanwhile`() =
        runTest {
            openStore().save(session)
            val started = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            val slow =
                object : SessionCipher {
                    override fun encrypt(plain: ByteArray) = plain.reversedArray()

                    override fun decrypt(encrypted: ByteArray): ByteArray {
                        started.countDown()
                        release.await()
                        return encrypted.reversedArray()
                    }
                }
            val store = openStore(slow)
            val newer = session.copy(accessToken = "access-newer", refreshToken = "refresh-newer")

            withContext(Dispatchers.IO) {
                val firstRead = async { store.current() }
                started.await()
                val saving = async { store.save(newer) }
                release.countDown()
                firstRead.await()
                saving.await()
            }

            assertEquals(newer, store.current())
        }
}
