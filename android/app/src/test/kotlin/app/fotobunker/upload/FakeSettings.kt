package app.fotobunker.upload

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** An in-memory [UploadSettingsStore]. */
class FakeSettings(
    initial: UploadSettings = UploadSettings(),
) : UploadSettingsStore {
    private val state = MutableStateFlow(initial)
    private val watermarks = mutableMapOf<String, Long>()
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

    override suspend fun backupWatermark(collection: String): Long = watermarks[collection] ?: 0L

    override suspend fun setBackupWatermark(
        collection: String,
        id: Long,
    ) {
        watermarks[collection] = id
    }

    override suspend fun resetBackup() {
        state.value = state.value.copy(autoBackup = false)
        watermarks.clear()
    }

    override suspend fun backupVersion(): String? = null

    override suspend fun setBackupVersion(version: String) = Unit
}
