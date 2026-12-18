package app.fotobunker.upload.freespace

import android.content.IntentSender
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface FreeSpaceStep {
    data object Idle : FreeSpaceStep

    data class Checking(
        val checked: Int,
        val total: Int,
    ) : FreeSpaceStep

    /** Verified and waiting for the person's yes. */
    data class Offer(
        val ready: FreeSpaceCheck.Ready,
        val canTrash: Boolean,
    ) : FreeSpaceStep

    data class NothingToFree(
        val skipped: Int,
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
    val prompt: IntentSender? = null,
)

@HiltViewModel
class FreeSpaceViewModel
    @Inject
    constructor(
        dao: UploadDao,
        private val planner: FreeSpacePlanner,
        private val settlement: FreeSpaceSettlement,
        private val removal: PhoneRemoval,
    ) : ViewModel() {
        private val step = MutableStateFlow<FreeSpaceStep>(FreeSpaceStep.Idle)
        private val prompt = MutableStateFlow<IntentSender?>(null)
        private var offered: List<UploadItem> = emptyList()
        private var mode = RemovalMode.DELETE
        private var current = 0
        private var job: Job? = null

        val state: StateFlow<FreeSpaceUiState> =
            combine(dao.observeFreeable(), step, prompt, ::FreeSpaceUiState)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), FreeSpaceUiState())

        /** Checks every candidate against the server and the file on the phone, then offers what passed. */
        fun check() {
            if (step.value !is FreeSpaceStep.Idle) return
            step.value = FreeSpaceStep.Checking(0, 0)
            job =
                viewModelScope.launch {
                    step.value =
                        when (val result = planner.check { checked, total -> step.value = FreeSpaceStep.Checking(checked, total) }) {
                            is FreeSpaceCheck.Ready -> FreeSpaceStep.Offer(result, canTrash = removal.canAskOnce)
                            is FreeSpaceCheck.NothingToFree -> FreeSpaceStep.NothingToFree(result.skipped)
                            FreeSpaceCheck.ServerUnavailable -> FreeSpaceStep.ServerUnavailable
                        }
                }
        }

        /** The person said yes to [removalMode]: the system asks once (Android 11+) or file by file (Android 10). */
        fun confirm(removalMode: RemovalMode) {
            val offer = step.value as? FreeSpaceStep.Offer ?: return
            offered = offer.ready.items
            mode = removalMode
            step.value = FreeSpaceStep.Removing
            if (removal.canAskOnce) {
                prompt.value = removal.batchPrompt(offered.map { it.sourceUri }, removalMode)
            } else {
                current = 0
                removeFrom(0, afterApproval = false)
            }
        }

        fun onPromptStarted() {
            prompt.value = null
        }

        /** The system prompt closed. Whatever the answer, what is really gone is found out by looking. */
        fun onPromptResult(approved: Boolean) {
            when {
                removal.canAskOnce || !approved -> finish()
                else -> removeFrom(current, afterApproval = true)
            }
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
                step.value = FreeSpaceStep.Finished(freed, mode)
            }
        }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }
