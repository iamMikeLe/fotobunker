package app.fotobunker.upload

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadQueueLoopTest {
    private val dao = FakeUploadDao()
    private val processed = mutableListOf<String>()
    private var outcomeFor: (UploadItem) -> ProcessOutcome? = { ProcessOutcome.Finished }

    private suspend fun queue(vararg names: String) =
        names.forEach {
            dao.insert(
                UploadItem(sourceUri = "content://$it", displayName = it, kind = MediaKind.PHOTO, mime = "image/jpeg", originalBytes = 3),
            )
        }

    private fun loop() =
        UploadQueueLoop(dao, videosAllowed = { true }) { item ->
            processed += item.displayName
            outcomeFor(item).also { outcome ->
                // Like the processor: an item that finished is no longer waiting.
                if (outcome == ProcessOutcome.Finished) dao.update(item.copy(status = UploadStatus.DONE))
            }
        }

    @Test
    fun `an item the server keeps refusing does not hold up the items behind it`() =
        runTest {
            queue("bad", "good-1", "good-2")
            outcomeFor = { if (it.displayName == "bad") ProcessOutcome.RetryLater else ProcessOutcome.Finished }

            val end = loop().run()

            assertEquals(listOf("bad", "good-1", "good-2"), processed)
            assertEquals(QueueEnd.RetryLater, end)
        }

    @Test
    fun `an item that just failed is not tried again in the same run`() =
        runTest {
            queue("bad")
            outcomeFor = { ProcessOutcome.RetryLater }

            assertEquals(QueueEnd.RetryLater, loop().run())

            assertEquals(listOf("bad"), processed)
        }

    @Test
    fun `no connection stops the run so the other items keep their attempts`() =
        runTest {
            queue("first", "second", "third")
            outcomeFor = { ProcessOutcome.NoConnection }

            assertEquals(QueueEnd.RetryLater, loop().run())

            assertEquals(listOf("first"), processed)
            assertEquals(listOf(0, 0, 0), dao.items.map { it.attempts })
        }

    @Test
    fun `a finished queue ends the run`() =
        runTest {
            queue("one", "two")

            assertEquals(QueueEnd.Finished, loop().run())

            assertEquals(listOf("one", "two"), processed)
        }

    @Test
    fun `a run stops when the account is gone`() =
        runTest {
            queue("one", "two")
            outcomeFor = { null }

            assertEquals(QueueEnd.AccountGone, loop().run())

            assertEquals(listOf("one"), processed)
        }
}
