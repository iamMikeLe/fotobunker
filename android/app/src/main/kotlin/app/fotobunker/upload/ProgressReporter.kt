package app.fotobunker.upload

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/** Writes progress to the queue at most a few times a second, however fast bytes go out. */
@OptIn(FlowPreview::class)
internal class ProgressReporter(
    scope: CoroutineScope,
    write: suspend (Float) -> Unit,
) {
    private val latest = MutableStateFlow(0f)
    private val job = scope.launch { latest.sample(SAMPLE_MILLIS).collect(write) }

    fun report(
        done: Long,
        total: Long,
    ) = report(if (total > 0) done.toFloat() / total else 0f)

    fun report(fraction: Float) {
        latest.value = fraction.coerceIn(0f, 1f)
    }

    fun stop() = job.cancel()

    private companion object {
        const val SAMPLE_MILLIS = 300L
    }
}
