package app.fotobunker.upload

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class UploadUiState(
    val items: List<UploadItem> = emptyList(),
    val settings: UploadSettings = UploadSettings(),
    /** All finished items, also those the list no longer shows. */
    val finishedCount: Int = 0,
    val totalCount: Int = 0,
) {
    /** Total size of the finished items that were optimised, before and after; null when none were. */
    val savedSizes: Pair<Long, Long>?
        get() {
            val optimised = items.filter { it.status == UploadStatus.DONE && it.optimisedBytes != null }
            if (optimised.isEmpty()) return null
            return optimised.sumOf { it.originalBytes } to optimised.sumOf { checkNotNull(it.optimisedBytes) }
        }
}

@HiltViewModel
class UploadViewModel
    @Inject
    constructor(
        private val queue: UploadQueue,
        private val settingsStore: UploadSettingsStore,
        private val scheduler: UploadScheduler,
    ) : ViewModel() {
        val state: StateFlow<UploadUiState> =
            combine(queue.items, settingsStore.settings, queue.finishedCount, queue.totalCount, ::UploadUiState)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UploadUiState())

        init {
            // Anything still waiting from an earlier run gets a worker again, and the camera folder is looked at.
            viewModelScope.launch {
                if (settingsStore.current().autoBackup) scheduler.setBackupScan(true)
                scheduler.schedule()
            }
        }

        fun onPicked(uris: List<String>) {
            viewModelScope.launch {
                queue.enqueue(uris)
                scheduler.schedule()
            }
        }

        fun retry(item: UploadItem) = launchAndSchedule { queue.retry(item) }

        fun retryAllFailed() = launchAndSchedule { queue.retryAllFailed() }

        fun clearFinished() {
            viewModelScope.launch { queue.clearFinished() }
        }

        fun setWifiOnly(enabled: Boolean) = launchAndSchedule { settingsStore.setWifiOnly(enabled) }

        fun setChargingOnlyForVideos(enabled: Boolean) = launchAndSchedule { settingsStore.setChargingOnlyForVideos(enabled) }

        fun setAutoBackup(enabled: Boolean) {
            viewModelScope.launch {
                settingsStore.setAutoBackup(enabled)
                scheduler.setBackupScan(enabled)
            }
        }

        fun setSwitchesPanelOpen(open: Boolean) {
            viewModelScope.launch { settingsStore.setSwitchesPanelOpen(open) }
        }

        private fun launchAndSchedule(change: suspend () -> Unit) {
            viewModelScope.launch {
                change()
                scheduler.schedule()
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }
