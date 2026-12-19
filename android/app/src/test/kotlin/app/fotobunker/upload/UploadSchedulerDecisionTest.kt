package app.fotobunker.upload

import androidx.work.WorkInfo.State
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadSchedulerDecisionTest {
    @Test
    fun `waiting work is replaced, or kept at a start or sign in`() {
        assertEquals(EnqueueDecision.Replace, decideEnqueue(listOf(State.ENQUEUED), keepEnqueued = false))
        assertEquals(EnqueueDecision.Skip, decideEnqueue(listOf(State.ENQUEUED), keepEnqueued = true))
        assertEquals(EnqueueDecision.Replace, decideEnqueue(emptyList(), keepEnqueued = true))
    }

    @Test
    fun `running work is followed by the new request, and blocked work is left`() {
        assertEquals(EnqueueDecision.Append, decideEnqueue(listOf(State.RUNNING), keepEnqueued = true))
        assertEquals(EnqueueDecision.Skip, decideEnqueue(listOf(State.BLOCKED, State.RUNNING), keepEnqueued = false))
    }
}
