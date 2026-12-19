package app.fotobunker.session

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

class DataStoreLastAccountStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataStore by lazy { PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "last.preferences_pb") } }
    private val store by lazy { DataStoreLastAccountStore(dataStore) }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `an account is read back as it was written`() =
        runTest {
            val account = Account("https://photos.example.com", UUID.randomUUID())

            store.set(account)

            assertEquals(account, store.get())
        }

    @Test
    fun `nothing is stored before the first sign in, and after clearing`() =
        runTest {
            assertNull(store.get())

            store.set(Account("https://photos.example.com", UUID.randomUUID()))
            store.clear()

            assertNull(store.get())
        }

    @Test
    fun `a damaged value counts as no account`() =
        runTest {
            dataStore.edit { it[stringPreferencesKey("last_account")] = "not-an-account" }

            assertNull(store.get())
        }
}
