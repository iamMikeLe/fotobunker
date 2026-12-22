package app.fotobunker.settings

import app.fotobunker.api.generated.model.Role
import app.fotobunker.library.StorageSummary
import app.fotobunker.optimise.BuiltInPresets
import app.fotobunker.optimise.PresetCatalog
import app.fotobunker.optimise.PresetStore
import app.fotobunker.session.Session
import app.fotobunker.session.SessionRepository
import app.fotobunker.session.SignInResult
import app.fotobunker.theme.ThemeChoice
import app.fotobunker.theme.ThemeStore
import app.fotobunker.upload.UploadSettings
import app.fotobunker.upload.UploadSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private class FakeUploadSettings : UploadSettingsStore {
        val state = MutableStateFlow(UploadSettings())
        override val settings: Flow<UploadSettings> = state

        override suspend fun setWifiOnly(enabled: Boolean) {
            state.value = state.value.copy(wifiOnly = enabled)
        }

        override suspend fun setChargingOnlyForVideos(enabled: Boolean) {
            state.value = state.value.copy(chargingOnlyForVideos = enabled)
        }

        override suspend fun setAutoBackup(enabled: Boolean) {
            state.value = state.value.copy(autoBackup = enabled)
        }

        override suspend fun setSwitchesPanelOpen(open: Boolean) {
            state.value = state.value.copy(switchesPanelOpen = open)
        }

        override suspend fun backupWatermark(collection: String) = 0L

        override suspend fun setBackupWatermark(
            collection: String,
            id: Long,
        ) = Unit

        override suspend fun resetBackup() = Unit

        override suspend fun backupVersion(): String? = null

        override suspend fun setBackupVersion(version: String) = Unit
    }

    private class FakeThemeStore : ThemeStore {
        val state = MutableStateFlow(ThemeChoice.SYSTEM)
        override val choice: Flow<ThemeChoice> = state

        override suspend fun set(choice: ThemeChoice) {
            state.value = choice
        }
    }

    private class FakePresetStore : PresetStore {
        var selected: String? = null

        override suspend fun selectedName() = selected

        override suspend fun setSelectedName(name: String) {
            selected = name
        }

        var remembered: PresetCatalog? = null

        override suspend fun cachedCatalog(): PresetCatalog? = remembered

        override suspend fun cacheCatalog(catalog: PresetCatalog) = Unit

        override suspend fun clear() {
            selected = null
            remembered = null
        }
    }

    private class FakeServer : SettingsServer {
        var choices: PresetCatalog? = PresetCatalog(BuiltInPresets.all, "space_saver")
        var summary: StorageSummary? = StorageSummary(usedBytes = 10, savedBytes = 5, quotaBytes = null)

        override suspend fun presets() = choices ?: throw IOException("offline")

        override suspend fun storage() = summary ?: throw IOException("offline")
    }

    private class FakeSessions(
        role: Role,
    ) : SessionRepository {
        override val session: Flow<Session?> = MutableStateFlow(Session("https://example.com", "a", "r", UUID.randomUUID(), role))

        override suspend fun signIn(
            serverAddress: String,
            username: String,
            password: String,
        ): SignInResult = SignInResult.Success

        override suspend fun signOut() = Unit
    }

    private class FakeRescheduler : UploadRescheduler {
        var rulesChanged = 0
        val scans = mutableListOf<Boolean>()

        override suspend fun rulesChanged() {
            rulesChanged += 1
        }

        override fun setBackupScan(enabled: Boolean) {
            scans += enabled
        }
    }

    private val uploads = FakeUploadSettings()
    private val themes = FakeThemeStore()
    private val presets = FakePresetStore()
    private val server = FakeServer()
    private val rescheduler = FakeRescheduler()

    @Before
    fun setMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun resetMainDispatcher() {
        Dispatchers.resetMain()
    }

    private fun viewModel(role: Role = Role.USER) = SettingsViewModel(uploads, themes, presets, server, FakeSessions(role), rescheduler)

    @Test
    fun `saves the backup rules and tells the uploads to apply them`() =
        runTest {
            val viewModel = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

            viewModel.setWifiOnly(false)
            viewModel.setChargingOnlyForVideos(true)
            viewModel.setAutoBackup(true)
            viewModel.setAutoBackup(false)

            assertEquals(UploadSettings(wifiOnly = false, chargingOnlyForVideos = true, autoBackup = false), viewModel.state.value.upload)
            assertEquals(2, rescheduler.rulesChanged)
            assertEquals(listOf(true, false), rescheduler.scans)
        }

    @Test
    fun `saves the theme and the chosen preset`() =
        runTest {
            val viewModel = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

            viewModel.setTheme(ThemeChoice.SAND)
            viewModel.choosePreset("space_saver")

            assertEquals(ThemeChoice.SAND, themes.state.value)
            assertEquals(ThemeChoice.SAND, viewModel.state.value.theme)
            assertEquals("space_saver", presets.selected)
            assertEquals("space_saver", viewModel.state.value.selectedPreset)
        }

    @Test
    fun `shows the server's presets, and its default until one is chosen`() =
        runTest {
            val viewModel = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

            val state = viewModel.state.value
            assertEquals("space_saver", state.presets?.defaultName)
            assertEquals("space_saver", state.selectedPreset)
            assertEquals(StorageSummary(10, 5, null), state.storage)
        }

    @Test
    fun `an unreachable server leaves the preset list and the storage empty but keeps the saved choice`() =
        runTest {
            server.choices = null
            server.summary = null
            presets.selected = "high_quality"
            val viewModel = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }

            assertNull(viewModel.state.value.presets)
            assertNull(viewModel.state.value.storage)
            assertEquals("high_quality", viewModel.state.value.selectedPreset)
        }

    @Test
    fun `an unreachable server falls back to the default it sent last time, then to balanced`() =
        runTest {
            server.choices = null
            presets.remembered = PresetCatalog(BuiltInPresets.all, "high_quality")
            val remembered = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { remembered.state.collect {} }
            assertEquals("high_quality", remembered.state.value.selectedPreset)

            presets.remembered = null
            val unknown = viewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { unknown.state.collect {} }
            assertEquals("balanced", unknown.state.value.selectedPreset)
        }

    @Test
    fun `only an admin sees the admin section`() =
        runTest {
            val admin = viewModel(Role.ADMIN)
            val person = viewModel(Role.USER)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { admin.state.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { person.state.collect {} }

            assertTrue(admin.state.value.isAdmin)
            assertFalse(person.state.value.isAdmin)
        }
}
