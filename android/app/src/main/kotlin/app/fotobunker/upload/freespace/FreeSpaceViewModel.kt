package app.fotobunker.upload.freespace

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.fotobunker.upload.UploadDao
import app.fotobunker.upload.UploadItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface FreeSpaceStep {
    data object Idle : FreeSpaceStep

    data class Checking(
        val checkedBytes: Long,
        val totalBytes: Long,
    ) : FreeSpaceStep {
        val percent: Int get() = if (totalBytes <= 0) 0 else (checkedBytes * PERCENT / totalBytes).toInt()
    }

    /** Verified and waiting for the person's yes. */
    data class Offer(
        val ready: FreeSpaceCheck.Ready,
        val canTrash: Boolean,
    ) : FreeSpaceStep

    data class NothingToFree(
        val skipped: Int,
        val redacted: Int,
    ) : FreeSpaceStep

    data object ServerUnavailable : FreeSpaceStep

    /** The system prompt is open or files are being removed. */
    data object Removing : FreeSpaceStep

    data class Finished(
        val freed: FreedSpace,
        val mode: RemovalMode,
    ) : FreeSpaceStep
}

data class FreeSpaceUiState(
    val totals: FreeableTotals = FreeableTotals(),
    val step: FreeSpaceStep = FreeSpaceStep.Idle,
    /** A system prompt the screen has to start, once; then [FreeSpaceViewModel.onPromptStarted]. */
    val prompt: SystemPrompt? = null,
)

private const val PERCENT = 100L

/** One system prompt covers at most this many files, so a big library is asked about in steps. */
private const val DEFAULT_FILES_PER_PROMPT = 500

@HiltViewModel
class FreeSpaceViewModel
    @Inject
    constructor(
        private val dao: UploadDao,
        private val planner: FreeSpacePlanner,
        private val settlement: FreeSpaceSettlement,
        private val removal: PhoneRemoval,
        saved: SavedStateHandle,
    ) : ViewModel() {
        private val progress = RemovalProgress(saved)
        private val step = MutableStateFlow<FreeSpaceStep>(FreeSpaceStep.Idle)
        private val prompt = MutableStateFlow<SystemPrompt?>(null)
        private var offered: List<UploadItem> = emptyList()
        private var mode = RemovalMode.DELETE
        private var current = 0
        private var chunkIndex = 0
        private var job: Job? = null
        private var stamps: Map<Long, FileStamp> = emptyMap()
        private var restored = false
        private var restoreTimer: Job? = null
        private var askedBeforeRestore: Set<Long> = emptySet()

        /** Settable so a test can use small batches. */
        internal var filesPerPrompt = DEFAULT_FILES_PER_PROMPT

        val state: StateFlow<FreeSpaceUiState> =
            combine(dao.observeFreeable(), step, prompt, ::FreeSpaceUiState)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FreeSpaceUiState())

        init {
            // The app was ended while a removal was under way. Nothing more is asked or removed: what was asked is counted
            // once the open prompt answers, or at once when none was open. The person starts again for the rest.
            if (progress.isUnderWay) {
                restored = true
                mode = progress.mode
                askedBeforeRestore = progress.asked.toSet()
                step.value = FreeSpaceStep.Removing
                if (progress.promptOpen) {
                    // The answer comes with the screen; if it never does, the person is not left on this step.
                    restoreTimer =
                        viewModelScope.launch {
                            delay(RESTORED_WAIT_MILLIS)
                            if (step.value is FreeSpaceStep.Removing) finishRestored()
                        }
                } else {
                    finishRestored()
                }
            }
        }

        // Only rows the queue still shows as finished and confirmed on the server are looked at, and only to count.
        private fun finishRestored() {
            viewModelScope.launch {
                val freed =
                    withContext(Dispatchers.IO) {
                        settlement.settle(dao.freeable().filter { it.isFreeable() && it.id in askedBeforeRestore })
                    }
                progress.clear()
                step.value = FreeSpaceStep.Finished(freed, mode)
            }
        }

        /** Checks every candidate against the server and the file on the phone, then offers what passed. */
        fun check() {
            if (step.value !is FreeSpaceStep.Idle) return
            step.value = FreeSpaceStep.Checking(0, 0)
            job =
                viewModelScope.launch {
                    step.value =
                        when (
                            val result =
                                planner.check { checked, total ->
                                    // Only while still checking, so a late report cannot bring the card back after Cancel.
                                    step.update { if (it is FreeSpaceStep.Checking) FreeSpaceStep.Checking(checked, total) else it }
                                }
                        ) {
                            is FreeSpaceCheck.Ready -> FreeSpaceStep.Offer(result, canTrash = removal.canAskOnce)
                            is FreeSpaceCheck.NothingToFree -> FreeSpaceStep.NothingToFree(result.skipped, result.redacted)
                            FreeSpaceCheck.ServerUnavailable -> FreeSpaceStep.ServerUnavailable
                        }
                }
        }

        /**
         * The person said yes to [removalMode]. Each file is compared once more with how it looked when it was checked;
         * a changed one is dropped, and again right before it is asked about. Then the system asks once per 500 files
         * (Android 11+) or file by file (Android 10).
         */
        fun confirm(removalMode: RemovalMode) {
            val offer = step.value as? FreeSpaceStep.Offer ?: return
            // A new removal ends the restored state: its timer and its old ids must not touch this one.
            restored = false
            restoreTimer?.cancel()
            askedBeforeRestore = emptySet()
            mode = removalMode
            stamps = offer.ready.stamps
            step.value = FreeSpaceStep.Removing
            viewModelScope.launch {
                offered = unchanged(offer.ready.items)
                progress.begin(removalMode)
                when {
                    offered.isEmpty() -> finish()
                    removal.canAskOnce -> askBatch(0)
                    else -> {
                        current = 0
                        removeFrom(0, afterApproval = false)
                    }
                }
            }
        }

        // The files that still look as they did when they were checked.
        private suspend fun unchanged(items: List<UploadItem>): List<UploadItem> =
            withContext(Dispatchers.IO) { items.filter { removal.stamp(it.sourceUri)?.let { stamp -> stamp == stamps[it.id] } == true } }

        fun onPromptStarted() {
            prompt.value = null
            progress.promptOpen = true
        }

        /** The system prompt closed. Whatever the answer, what is really gone is found out by looking. */
        fun onPromptResult(approved: Boolean) {
            // After starting again, an answer that comes before the new prompt was shown is the old prompt's: ignored.
            // Once the new prompt is shown there is one dialog at a time, so its answer cannot be told from another.
            if (!restored && !progress.promptOpen) return
            progress.promptOpen = false
            if (restored) {
                // Answered: the wait must not count the files a second time.
                restoreTimer?.cancel()
                finishRestored()
                return
            }
            viewModelScope.launch {
                when {
                    removal.canAskOnce -> if (approved) askBatch(chunkIndex + 1) else finish()
                    !approved -> finish()
                    else -> removeFrom(current, afterApproval = true)
                }
            }
        }

        // The next batch, from [from] on, that still has files to ask about; files that changed since they were checked are left out.
        private suspend fun askBatch(from: Int) {
            val batches = offered.chunked(filesPerPrompt)
            for (index in from until batches.size) {
                val items = if (index == 0) batches[0] else unchanged(batches[index])
                if (items.isEmpty()) continue
                chunkIndex = index
                progress.ask(items.map { it.id })
                prompt.value = removal.batchPrompt(items.map { it.sourceUri }, mode)
                return
            }
            finish()
        }

        fun dismiss() {
            if (step.value is FreeSpaceStep.Removing) return
            job?.cancel()
            step.value = FreeSpaceStep.Idle
        }

        // Android 10: one file at a time; a file that needs approval pauses the loop until the prompt answers.
        private fun removeFrom(
            start: Int,
            afterApproval: Boolean,
        ) {
            viewModelScope.launch {
                var index = start
                var retrying = afterApproval
                while (index < offered.size) {
                    val item = offered[index]
                    // A file that changed since it was checked is left alone; one that was approved is not looked at again.
                    if (!retrying && unchanged(listOf(item)).isEmpty()) {
                        index++
                        continue
                    }
                    progress.ask(listOf(item.id))
                    val result = withContext(Dispatchers.IO) { removal.removeOne(item.sourceUri) }
                    if (result is SingleRemoval.NeedsApproval && !retrying) {
                        current = index
                        prompt.value = result.prompt
                        return@launch
                    }
                    retrying = false
                    index++
                }
                finish()
            }
        }

        private fun finish() {
            viewModelScope.launch {
                val freed = withContext(Dispatchers.IO) { settlement.settle(offered) }
                progress.clear()
                step.value = FreeSpaceStep.Finished(freed, mode)
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
            const val RESTORED_WAIT_MILLIS = 120_000L
        }
    }
