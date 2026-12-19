package app.fotobunker.upload.freespace

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.fotobunker.upload.UploadDao
import app.fotobunker.upload.UploadItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
        private var restoring: Job? = null

        /** Settable so a test can use small batches. */
        internal var filesPerPrompt = DEFAULT_FILES_PER_PROMPT

        val state: StateFlow<FreeSpaceUiState> =
            combine(dao.observeFreeable(), step, prompt, ::FreeSpaceUiState)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FreeSpaceUiState())

        init {
            // The app was ended while the system prompt was open: the screen waits for the prompt's answer.
            if (progress.isUnderWay) {
                step.value = FreeSpaceStep.Removing
                restoring = viewModelScope.launch { restore() }
            }
        }

        // The files are found again by their ids, and only those the queue still shows as finished and confirmed on the server.
        private suspend fun restore() {
            val ids = progress.ids.toSet()
            offered = withContext(Dispatchers.IO) { dao.freeable().filter { it.isFreeable() && it.id in ids } }
            mode = progress.mode
            chunkIndex = progress.batch
            current = offered.indexOfFirst { it.id >= progress.currentId }.takeIf { it >= 0 } ?: offered.size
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
         * a changed one is dropped. Then the system asks once per 500 files (Android 11+) or file by file (Android 10).
         */
        fun confirm(removalMode: RemovalMode) {
            val offer = step.value as? FreeSpaceStep.Offer ?: return
            mode = removalMode
            step.value = FreeSpaceStep.Removing
            viewModelScope.launch {
                offered =
                    withContext(Dispatchers.IO) {
                        offer.ready.items.filter { item ->
                            removal.stamp(item.sourceUri)?.let { it == offer.ready.stamps[item.id] } == true
                        }
                    }
                progress.ids = offered.map { it.id }
                progress.mode = removalMode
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

        fun onPromptStarted() {
            prompt.value = null
        }

        /** The system prompt closed. Whatever the answer, what is really gone is found out by looking. */
        fun onPromptResult(approved: Boolean) {
            viewModelScope.launch {
                restoring?.join()
                when {
                    removal.canAskOnce -> if (approved) askBatch(chunkIndex + 1) else finish()
                    !approved -> finish()
                    else -> removeFrom(current, afterApproval = offered.getOrNull(current)?.id == progress.currentId)
                }
            }
        }

        // The next batch, from [from] on, that still has files to ask about: the prompts keep the batches they had before a restore.
        private fun askBatch(from: Int) {
            val batches = progress.ids.chunked(filesPerPrompt)
            for (index in from until batches.size) {
                val ids = batches[index].toSet()
                val uris = offered.filter { it.id in ids }.map { it.sourceUri }
                if (uris.isEmpty()) continue
                chunkIndex = index
                progress.batch = index
                prompt.value = removal.batchPrompt(uris, mode)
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
                    val result = withContext(Dispatchers.IO) { removal.removeOne(offered[index].sourceUri) }
                    if (result is SingleRemoval.NeedsApproval && !retrying) {
                        current = index
                        progress.currentId = offered[index].id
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
        }
    }
