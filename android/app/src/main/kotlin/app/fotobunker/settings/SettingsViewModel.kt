package app.fotobunker.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.fotobunker.api.generated.model.Role
import app.fotobunker.library.StorageSummary
import app.fotobunker.optimise.BuiltInPresets
import app.fotobunker.optimise.PresetCatalog
import app.fotobunker.optimise.PresetStore
import app.fotobunker.session.SessionRepository
import app.fotobunker.theme.ThemeChoice
import app.fotobunker.theme.ThemeStore
import app.fotobunker.upload.UploadSettings
import app.fotobunker.upload.UploadSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

data class SettingsUiState(
    val upload: UploadSettings = UploadSettings(),
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    /** Null until the server answers, and when it cannot be reached. */
    val presets: PresetCatalog? = null,
    /** The preset the phone optimises with: the person's choice, else the server's default, else Balanced. */
    val selectedPreset: String = BuiltInPresets.DEFAULT_NAME,
    /** The list from the last time the server answered; shown when it cannot be reached now. */
    val rememberedPresets: PresetCatalog? = null,
    val storage: StorageSummary? = null,
    val isAdmin: Boolean = false,
)

/** What the server and the preset store told the view model, apart from the settings that change by themselves. */
private data class Loaded(
    val presets: PresetCatalog? = null,
    /** The person's own choice; null until they make one. */
    val chosenPreset: String? = null,
    val remembered: PresetCatalog? = null,
    val storage: StorageSummary? = null,
)

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val uploadSettings: UploadSettingsStore,
        private val themeStore: ThemeStore,
        private val presetStore: PresetStore,
        private val server: SettingsServer,
        sessions: SessionRepository,
        private val rescheduler: UploadRescheduler,
    ) : ViewModel() {
        private val loaded = MutableStateFlow(Loaded())

        val state: StateFlow<SettingsUiState> =
            combine(
                uploadSettings.settings,
                themeStore.choice,
                sessions.session.map { it?.role == Role.ADMIN },
                loaded,
            ) { upload, theme, isAdmin, loaded ->
                SettingsUiState(
                    upload,
                    theme,
                    loaded.presets,
                    loaded.chosenPreset ?: loaded.presets?.defaultName ?: loaded.remembered?.defaultName ?: BuiltInPresets.DEFAULT_NAME,
                    loaded.remembered,
                    loaded.storage,
                    isAdmin,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), SettingsUiState())

        init {
            refresh()
        }

        fun refresh() {
            viewModelScope.launch {
                val chosen = presetStore.selectedName()
                val remembered = presetStore.cachedCatalog()
                loaded.update { it.copy(chosenPreset = chosen, remembered = remembered) }
            }
            // A server that cannot be reached leaves the card and the list out; the saved choice still shows.
            viewModelScope.launch {
                val presets =
                    try {
                        server.presets()
                    } catch (_: IOException) {
                        null
                    }
                loaded.update { it.copy(presets = presets ?: it.presets) }
            }
            viewModelScope.launch {
                val storage =
                    try {
                        server.storage()
                    } catch (_: IOException) {
                        null
                    }
                loaded.update { it.copy(storage = storage ?: it.storage) }
            }
        }

        fun choosePreset(name: String) {
            viewModelScope.launch {
                presetStore.setSelectedName(name)
                loaded.update { it.copy(chosenPreset = name) }
            }
        }

        fun setTheme(choice: ThemeChoice) {
            viewModelScope.launch { themeStore.set(choice) }
        }

        fun setWifiOnly(enabled: Boolean) = saveAndReschedule { uploadSettings.setWifiOnly(enabled) }

        fun setChargingOnlyForVideos(enabled: Boolean) = saveAndReschedule { uploadSettings.setChargingOnlyForVideos(enabled) }

        fun setAutoBackup(enabled: Boolean) {
            viewModelScope.launch {
                uploadSettings.setAutoBackup(enabled)
                rescheduler.setBackupScan(enabled)
            }
        }

        private fun saveAndReschedule(change: suspend () -> Unit) {
            viewModelScope.launch {
                change()
                rescheduler.rulesChanged()
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }
