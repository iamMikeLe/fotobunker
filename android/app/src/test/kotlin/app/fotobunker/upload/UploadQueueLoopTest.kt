package app.fotobunker.upload

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadQueueLoopTest {
    private val dao = FakeUploadDao()
    private val processed = mutableListOf<String>()
    private val counted = mutableListOf<Boolean>()
    private var outcomeFor: (UploadItem) -> ProcessOutcome? = { ProcessOutcome.Finished }

    private suspend fun queue(vararg names: String) =
        names.forEach {
            dao.insert(
                UploadItem(sourceUri = "content://$it", displayName = it, kind = MediaKind.PHOTO, mime = "image/jpeg", originalBytes = 3),
            )
        }

    private fun loop(
        whenEmpty: suspend () -> Unit = {},
        afterEach: suspend () -> Unit = {},
    ) = UploadQueueLoop(dao, videosAllowed = { true }, whenEmpty = whenEmpty) { item, countAttempt ->
        processed += item.displayName
        counted += countAttempt
        outcomeFor(item).also { outcome ->
            // Like the processor: an item that finished is no longer waiting.
            if (outcome == ProcessOutcome.Finished) dao.update(item.copy(status = UploadStatus.DONE))
            afterEach()
        }
    }

    @Test
    fun `an item that failed does not hold up the items behind it`() =
        runTest {
            queue("bad", "good-1", "good-2")
            outcomeFor = { if (it.displayName == "bad") ProcessOutcome.ItemFailed else ProcessOutcome.Finished }

            val end = loop().run()

            assertEquals(listOf("bad", "good-1", "good-2"), processed)
            assertEquals(QueueEnd.RetryLater, end)
        }

    @Test
    fun `an item that just failed is not tried again in the same run`() =
        runTest {
            queue("bad")
            outcomeFor = { ProcessOutcome.ItemFailed }

            assertEquals(QueueEnd.RetryLater, loop().run())

            assertEquals(listOf("bad"), processed)
        }

    @Test
    fun `an unavailable server stops the run`() =
        runTest {
            for (outcome in listOf(ProcessOutcome.ServerUnavailable)) {
                processed.clear()
                dao.deleteAll()
                queue("first", "second", "third")
                outcomeFor = { outcome }

                assertEquals(QueueEnd.RetryLater, loop().run())

                assertEquals(listOf("first"), processed)
            }
        }

    @Test
    fun `only the first of a row of failures counts, and the run stops after three`() =
        runTest {
            queue("a", "b", "c", "d")
            outcomeFor = { ProcessOutcome.ItemFailed }

            assertEquals(QueueEnd.RetryLater, loop().run())

            assertEquals(listOf("a", "b", "c"), processed)
            assertEquals(listOf(true, false, false), counted)
        }

    @Test
    fun `a failure that cost nothing leaves the charge for the next failure of the row`() =
        runTest {
            queue("progressed", "bad", "bad-too", "bad-three")
            outcomeFor = { if (it.displayName == "progressed") ProcessOutcome.ItemFailedFree else ProcessOutcome.ItemFailed }

            loop().run()

            assertEquals(listOf("progressed", "bad", "bad-too"), processed)
            assertEquals(listOf(true, true, false), counted)
        }

    @Test
    fun `a success ends a row of failures`() =
        runTest {
            queue("bad-1", "good", "bad-2", "bad-3")
            outcomeFor = { if (it.displayName.startsWith("bad")) ProcessOutcome.ItemFailed else ProcessOutcome.Finished }

            loop().run()

            assertEquals(listOf("bad-1", "good", "bad-2", "bad-3"), processed)
            assertEquals(listOf(true, false, true, false), counted)
        }

    @Test
    fun `an item added during the run is reached`() =
        runTest {
            queue("bad", "first")
            outcomeFor = { if (it.displayName == "bad") ProcessOutcome.ItemFailed else ProcessOutcome.Finished }
            var added = false

            loop {
                if (!added) {
                    added = true
                    queue("late")
                }
            }.run()

            assertEquals(listOf("bad", "first", "late"), processed)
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

    @Test
    fun `photos added while the queue runs empty are uploaded in the same run`() =
        runTest {
            queue("first")
            var asked = 0

            val end =
                loop(
                    whenEmpty = {
                        // The worker asks for the next request here; a photo is added at the same moment.
                        if (asked++ == 0) queue("late")
                    },
                ).run()

            assertEquals(listOf("first", "late"), processed)
            assertEquals(2, asked)
            assertEquals(QueueEnd.Finished, end)
        }

    @Test
    fun `a run that had a failure does not ask for the next request`() =
        runTest {
            queue("bad")
            outcomeFor = { ProcessOutcome.ItemFailed }
            var asked = 0

            assertEquals(QueueEnd.RetryLater, loop(whenEmpty = { asked++ }).run())

            assertEquals(0, asked)
        }
}
