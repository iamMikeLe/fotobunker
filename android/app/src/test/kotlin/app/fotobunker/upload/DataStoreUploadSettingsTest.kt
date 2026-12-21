package app.fotobunker.upload

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DataStoreUploadSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "upload.preferences_pb") }
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `the switches panel is closed until it is opened`() =
        runTest {
            assertFalse(DataStoreUploadSettings(dataStore).current().switchesPanelOpen)
        }

    @Test
    fun `the open state survives a new settings instance`() =
        runTest {
            DataStoreUploadSettings(dataStore).setSwitchesPanelOpen(true)

            assertTrue(DataStoreUploadSettings(dataStore).current().switchesPanelOpen)

            DataStoreUploadSettings(dataStore).setSwitchesPanelOpen(false)

            assertFalse(DataStoreUploadSettings(dataStore).current().switchesPanelOpen)
        }
}
