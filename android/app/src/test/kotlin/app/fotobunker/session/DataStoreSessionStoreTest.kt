package app.fotobunker.session

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.fotobunker.api.generated.model.Role
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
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
    fun `a cipher or keystore failure counts as signed out and drops the key`() =
        runTest {
            openStore().save(session)
            var discarded = false
            val broken =
                object : SessionCipher {
                    override fun encrypt(plain: ByteArray) = plain

                    override fun decrypt(encrypted: ByteArray): ByteArray = throw java.security.ProviderException("keystore died")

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
}
