package app.fotobunker.upload

import androidx.work.WorkInfo.State
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadSchedulerDecisionTest {
    private fun request(
        state: State,
        needsCharger: Boolean = false,
        inBackoff: Boolean = false,
    ) = ExistingRequest(state, needsCharger, inBackoff)

    private fun decide(
        existing: List<ExistingRequest>,
        needsCharger: Boolean = false,
        keepEnqueued: Boolean = false,
    ) = decideEnqueue(existing, needsCharger, keepEnqueued)

    @Test
    fun `waiting work is replaced, or kept at a start or sign in`() {
        assertEquals(EnqueueDecision.Replace, decide(listOf(request(State.ENQUEUED))))
        assertEquals(EnqueueDecision.Skip, decide(listOf(request(State.ENQUEUED)), keepEnqueued = true))
        assertEquals(EnqueueDecision.Replace, decide(emptyList(), keepEnqueued = true))
    }

    @Test
    fun `running work is followed by the new request`() {
        assertEquals(EnqueueDecision.Append, decide(listOf(request(State.RUNNING))))
        assertEquals(EnqueueDecision.Append, decide(listOf(request(State.RUNNING)), needsCharger = true))
    }

    @Test
    fun `running work is never joined by a second request, whatever the one behind it needs`() {
        val running = request(State.RUNNING)

        assertEquals(EnqueueDecision.Skip, decide(listOf(running, request(State.BLOCKED))))
        // Photos added now are reached by the worker that runs, which looks once more before it ends.
        assertEquals(EnqueueDecision.Skip, decide(listOf(running, request(State.BLOCKED, needsCharger = true))))
    }

    @Test
    fun `photos added while a charger only request waits are not held back by it`() {
        val waiting = listOf(request(State.ENQUEUED, needsCharger = true))

        assertEquals(EnqueueDecision.Replace, decide(waiting, needsCharger = false))
        assertEquals(EnqueueDecision.Replace, decide(waiting, needsCharger = false, keepEnqueued = true))
        assertEquals(EnqueueDecision.Skip, decide(waiting, needsCharger = true, keepEnqueued = true))
    }

    @Test
    fun `photos added while work waits for a retry with a request behind it do not wait for the backoff`() {
        val retrying = listOf(request(State.ENQUEUED, inBackoff = true), request(State.BLOCKED, needsCharger = true))

        assertEquals(EnqueueDecision.Replace, decide(retrying, needsCharger = false))
    }

    @Test
    fun `opening the app replaces work that only waits for a retry, and keeps work that waits for the network`() {
        assertEquals(EnqueueDecision.Replace, decide(listOf(request(State.ENQUEUED, inBackoff = true)), keepEnqueued = true))
        assertEquals(EnqueueDecision.Skip, decide(listOf(request(State.ENQUEUED)), keepEnqueued = true))
    }

    @Test
    fun `opening the app never touches running work`() {
        assertEquals(EnqueueDecision.Append, decide(listOf(request(State.RUNNING)), keepEnqueued = true))
    }
}
