package app.fotobunker.upload.freespace

import androidx.lifecycle.SavedStateHandle
import app.fotobunker.upload.ByteSource
import app.fotobunker.upload.FakeUploadDao
import app.fotobunker.upload.MediaAccess
import app.fotobunker.upload.MediaKind
import app.fotobunker.upload.Sha256Hasher
import app.fotobunker.upload.SourceUnavailableException
import app.fotobunker.upload.UploadItem
import app.fotobunker.upload.UploadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

@OptIn(ExperimentalCoroutinesApi::class)
class FreeSpaceViewModelTest {
    private val dao = FakeUploadDao()
    private val phone = mutableMapOf<String, ByteArray>()
    private val stamps = mutableMapOf<String, FileStamp>()
    private val prompts = mutableListOf<List<String>>()
    private var asksOnce = true
    private var singleRemoval: (String) -> SingleRemoval = { SingleRemoval.Refused }

    /** A file the phone's library takes a moment to look up. */
    private var slowLookup: String? = null

    private val media =
        object : MediaAccess {
            override fun describe(uri: String) = error("not used")

            override fun inspect(
                uri: String,
                kind: MediaKind,
            ) = error("not used")

            override fun open(uri: String): ByteSource {
                val bytes = phone[uri] ?: throw SourceUnavailableException("gone")
                return object : ByteSource {
                    override val length = bytes.size.toLong()

                    override fun open(offset: Long): InputStream = ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
                }
            }
        }

    private val removal =
        object : PhoneRemoval {
            override val canAskOnce get() = asksOnce

            override fun batchPrompt(
                uris: List<String>,
                mode: RemovalMode,
            ): SystemPrompt {
                prompts += uris
                return SystemPrompt { error("not used") }
            }

            override fun removeOne(uri: String): SingleRemoval = singleRemoval(uri)

            override fun stateOf(uri: String): PhoneFileState {
                if (uri == slowLookup) Thread.sleep(100)
                return if (uri in phone) PhoneFileState.PRESENT else PhoneFileState.GONE
            }

            override fun stamp(uri: String) = stamps[uri]
        }

    @Before
    fun useTestMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun resetMain() = Dispatchers.resetMain()

    private suspend fun uploaded(name: String) {
        val uri = "content://media/external/images/media/$name"
        val bytes = "photo $name".toByteArray()
        phone[uri] = bytes
        stamps[uri] = FileStamp(bytes.size.toLong(), 1, 1)
        dao.insert(
            UploadItem(
                sourceUri = uri,
                displayName = name,
                kind = MediaKind.PHOTO,
                mime = "image/jpeg",
                originalBytes = bytes.size.toLong(),
                status = UploadStatus.DONE,
                sha256 = Sha256Hasher.hex(ByteArrayInputStream(bytes)),
            ),
        )
    }

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()): FreeSpaceViewModel {
        val planner = FreeSpacePlanner(dao, media, removal, removal) { "media-$it" }
        return FreeSpaceViewModel(dao, planner, FreeSpaceSettlement(dao, removal), removal, saved).also { it.filesPerPrompt = 2 }
    }

    @Test
    fun aRefusedSecondPromptStillSettlesTheFirstOne() =
        runTest {
            listOf("1", "2", "3").forEach { uploaded(it) }
            val viewModel = viewModel()
            backgroundScope.launch { viewModel.state.collect {} }

            viewModel.check()
            viewModel.state.first { it.step is FreeSpaceStep.Offer }
            viewModel.confirm(RemovalMode.DELETE)
            viewModel.state.first { it.prompt != null }
            assertEquals(2, prompts.single().size)

            // The person allowed the first two files, then refused the last one.
            prompts.single().forEach { phone.remove(it) }
            viewModel.onPromptStarted()
            viewModel.onPromptResult(approved = true)
            viewModel.state.first { it.prompt != null }
            viewModel.onPromptStarted()
            viewModel.onPromptResult(approved = false)

            val finished = viewModel.state.first { it.step is FreeSpaceStep.Finished }.step as FreeSpaceStep.Finished
            assertEquals(2, finished.freed.removed)
            assertEquals(1, finished.freed.kept)
            assertEquals(listOf(true, true, false), dao.items.map { it.phoneCopyRemoved })
        }

    @Test
    fun aFileThatChangedBeforeThePromptIsDroppedFromIt() =
        runTest {
            listOf("1", "2").forEach { uploaded(it) }
            val viewModel = viewModel()
            backgroundScope.launch { viewModel.state.collect {} }

            viewModel.check()
            viewModel.state.first { it.step is FreeSpaceStep.Offer }
            val changed = "content://media/external/images/media/1"
            stamps[changed] = checkNotNull(stamps[changed]).copy(generation = 2)
            viewModel.confirm(RemovalMode.DELETE)
            viewModel.state.first { it.prompt != null }

            assertEquals(listOf(listOf("content://media/external/images/media/2")), prompts)
            assertTrue(dao.items.none { it.phoneCopyRemoved })
        }

    private fun media(name: String) = "content://media/external/images/media/$name"

    // The app is ended during the system prompt; the screen comes back with a new view model and the same saved state.
    // [started]: the screen had launched the prompt, so its answer is still to come.
    private suspend fun TestScope.promptOpenFor(
        saved: SavedStateHandle,
        names: List<String>,
        filesPerPrompt: Int = 2,
        mode: RemovalMode = RemovalMode.DELETE,
        started: Boolean = true,
    ): List<String> {
        names.forEach { uploaded(it) }
        val first = viewModel(saved).also { it.filesPerPrompt = filesPerPrompt }
        backgroundScope.launch { first.state.collect {} }
        first.check()
        first.state.first { it.step is FreeSpaceStep.Offer }
        first.confirm(mode)
        first.state.first { it.prompt != null }
        if (started) first.onPromptStarted()
        return prompts.single()
    }

    private fun TestScope.restored(saved: SavedStateHandle): FreeSpaceViewModel =
        viewModel(saved).also { backgroundScope.launch { it.state.collect {} } }

    private suspend fun FreeSpaceViewModel.finished(): FreeSpaceStep.Finished =
        state.first { it.step is FreeSpaceStep.Finished }.step as FreeSpaceStep.Finished

    @Test
    fun afterTheAppIsRestoredDuringThePromptTheResultCountsTheFilesThatWereRemoved() =
        runTest {
            val saved = SavedStateHandle()
            val asked = promptOpenFor(saved, listOf("1", "2", "3", "4"))
            asked.forEach { phone.remove(it) }

            val restored = restored(saved)
            restored.state.first { it.step is FreeSpaceStep.Removing }
            restored.onPromptResult(approved = true)

            val finished = restored.finished()
            assertEquals(2, finished.freed.removed)
            assertEquals(0, finished.freed.kept)
            assertEquals(listOf(true, true, false, false), dao.items.map { it.phoneCopyRemoved })
            // Nothing more is asked after a restore: the person starts again for the rest.
            assertEquals(1, prompts.size)
        }

    @Test
    fun afterTheAppIsRestoredAnAnswerEndsTheWaitSoTheFilesAreCountedOnce() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, listOf("1", "2")).forEach { phone.remove(it) }
            val restored = restored(saved)
            slowLookup = media("2")

            // The wait would run out while the files are still being counted.
            restored.onPromptResult(approved = true)
            Thread.sleep(50)
            advanceTimeBy(130_000)
            runCurrent()
            letBackgroundWorkFinish()

            assertEquals(2, restored.finished().freed.removed)
        }

    @Test
    fun afterTheAppIsRestoredARefusedPromptRemovesNothing() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, listOf("1", "2"))

            val restored = restored(saved)
            restored.onPromptResult(approved = false)

            val finished = restored.finished()
            assertEquals(0, finished.freed.removed)
            assertEquals(2, finished.freed.kept)
            assertTrue(dao.items.none { it.phoneCopyRemoved })
        }

    @Test
    fun afterTheAppIsRestoredAFileEditedMeanwhileIsNeverAskedAboutOrRemoved() =
        runTest {
            val saved = SavedStateHandle()
            val asked = promptOpenFor(saved, listOf("1", "2", "3", "4"))
            asked.forEach { phone.remove(it) }
            // A photo of the second batch is edited in place while the app is gone.
            stamps[media("3")] = checkNotNull(stamps[media("3")]).copy(generation = 9)

            val restored = restored(saved)
            restored.onPromptResult(approved = true)

            assertEquals(2, restored.finished().freed.removed)
            assertEquals(1, prompts.size)
            assertTrue(media("3") in phone)
            assertTrue(media("4") in phone)
        }

    @Test
    fun afterTheAppIsRestoredTheModeOfTheRemovalIsKept() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, listOf("1", "2"), mode = RemovalMode.TRASH)

            val restored = restored(saved)
            restored.onPromptResult(approved = false)

            assertEquals(RemovalMode.TRASH, restored.finished().mode)
        }

    @Test
    fun afterTheAppIsRestoredWithNoPromptOpenTheRemovalIsCountedAndFinished() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, listOf("1", "2"), started = false)

            val restored = restored(saved)

            val finished = restored.finished()
            assertEquals(0, finished.freed.removed)
            assertEquals(2, finished.freed.kept)
        }

    @Test
    fun afterTheAppIsRestoredAPromptThatNeverAnswersEndsAndALaterAnswerStillCounts() =
        runTest {
            val saved = SavedStateHandle()
            val asked = promptOpenFor(saved, listOf("1", "2"))

            val restored = restored(saved)
            restored.state.first { it.step is FreeSpaceStep.Removing }
            advanceTimeBy(130_000)
            runCurrent()
            assertEquals(0, restored.finished().freed.removed)

            asked.forEach { phone.remove(it) }
            restored.onPromptResult(approved = true)
            runCurrent()

            restored.state.first { (it.step as? FreeSpaceStep.Finished)?.freed?.removed == 2 }
        }

    @Test
    fun onAndroid10AfterARestoreNoFurtherFileIsAskedAbout() =
        runTest {
            asksOnce = false
            listOf("1", "2").forEach { uploaded(it) }
            val removed = mutableListOf<String>()
            singleRemoval = { uri ->
                removed += uri
                SingleRemoval.NeedsApproval { error("not used") }
            }
            val saved = SavedStateHandle()
            val first = viewModel(saved)
            backgroundScope.launch { first.state.collect {} }
            first.check()
            first.state.first { it.step is FreeSpaceStep.Offer }
            first.confirm(RemovalMode.DELETE)
            first.state.first { it.prompt != null }
            first.onPromptStarted()
            // The first file is removed with the person's approval; the second is edited while the app is gone.
            phone.remove(media("1"))
            stamps[media("2")] = checkNotNull(stamps[media("2")]).copy(generation = 9)

            val restored = restored(saved)
            restored.onPromptResult(approved = true)

            val finished = restored.finished()
            assertEquals(1, finished.freed.removed)
            assertEquals(listOf(media("1")), removed)
            assertTrue(media("2") in phone)
        }

    // After a restore the result is shown and dismissed; the person checks and confirms again in the same view model.
    private suspend fun FreeSpaceViewModel.startAgain() {
        dismiss()
        check()
        state.first { it.step is FreeSpaceStep.Offer }
        confirm(RemovalMode.DELETE)
    }

    // Work on the IO dispatcher finishes on a real thread: give anything unwanted time to show.
    private fun TestScope.letBackgroundWorkFinish() {
        Thread.sleep(300)
        runCurrent()
    }

    @Test
    fun startingAgainAfterARestoreAsksAboutEveryBatchAndCountsThem() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, listOf("1", "2", "3", "4", "5")).forEach { phone.remove(it) }
            val restored = restored(saved)
            restored.onPromptResult(approved = true)
            assertEquals(2, restored.finished().freed.removed)

            restored.startAgain()
            restored.state.first { it.prompt != null }
            assertEquals(listOf(media("3"), media("4")), prompts.last())
            prompts.last().forEach { phone.remove(it) }
            restored.onPromptStarted()
            restored.onPromptResult(approved = true)
            restored.state.first { it.prompt != null && prompts.size == 3 }
            assertEquals(listOf(media("5")), prompts.last())
            phone.remove(media("5"))
            restored.onPromptStarted()
            restored.onPromptResult(approved = true)

            restored.state.first { (it.step as? FreeSpaceStep.Finished)?.freed?.removed == 3 }
        }

    @Test
    fun onAndroid10StartingAgainAfterARestoreRemovesTheApprovedFile() =
        runTest {
            asksOnce = false
            listOf("1", "2").forEach { uploaded(it) }
            val approved = mutableSetOf<String>()
            singleRemoval = { uri ->
                if (uri in approved) {
                    phone.remove(uri)
                    SingleRemoval.Removed
                } else {
                    SingleRemoval.NeedsApproval { error("not used") }
                }
            }
            val saved = SavedStateHandle()
            val first = viewModel(saved)
            backgroundScope.launch { first.state.collect {} }
            first.check()
            first.state.first { it.step is FreeSpaceStep.Offer }
            first.confirm(RemovalMode.DELETE)
            first.state.first { it.prompt != null }
            first.onPromptStarted()
            phone.remove(media("1"))
            val restored = restored(saved)
            restored.onPromptResult(approved = true)
            assertEquals(1, restored.finished().freed.removed)

            restored.startAgain()
            restored.state.first { it.prompt != null }
            approved += media("2")
            restored.onPromptStarted()
            restored.onPromptResult(approved = true)

            restored.state.first { (it.step as? FreeSpaceStep.Finished)?.freed?.removed == 1 }
            assertTrue(media("2") !in phone)
        }

    @Test
    fun theTimerOfARestoreDoesNotEndALaterRemoval() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, listOf("1", "2", "3", "4")).forEach { phone.remove(it) }
            val restored = restored(saved)
            restored.onPromptResult(approved = true)
            restored.finished()
            restored.startAgain()
            restored.state.first { it.prompt != null }

            advanceTimeBy(130_000)
            runCurrent()
            letBackgroundWorkFinish()

            assertTrue(restored.state.value.step is FreeSpaceStep.Removing)
        }

    @Test
    fun anAnswerToTheOldPromptThatArrivesAfterStartingAgainIsIgnored() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, listOf("1", "2", "3", "4")).forEach { phone.remove(it) }
            val restored = restored(saved)
            restored.state.first { it.step is FreeSpaceStep.Removing }
            advanceTimeBy(130_000)
            runCurrent()
            restored.finished()
            restored.startAgain()
            restored.state.first { it.prompt != null }

            // The new prompt has not been shown yet, so this answer cannot be for it.
            restored.onPromptResult(approved = true)
            runCurrent()
            letBackgroundWorkFinish()

            assertEquals(2, prompts.size)
            assertTrue(restored.state.value.step is FreeSpaceStep.Removing)
        }

    @Test
    fun theSavedStateForAThousandFilesHoldsOnlyTheirIds() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, (1..1000).map { it.toString() }, filesPerPrompt = 1000)

            val values = saved.keys().mapNotNull { saved.get<Any>(it) }
            assertTrue(values.all { it is LongArray || it is Boolean || it is String })
            assertEquals(1000, values.filterIsInstance<LongArray>().sumOf { it.size })
        }

    @Test
    fun aFileEditedBetweenTwoBatchesIsLeftOutOfTheSecondPrompt() =
        runTest {
            listOf("1", "2", "3", "4").forEach { uploaded(it) }
            val viewModel = viewModel()
            backgroundScope.launch { viewModel.state.collect {} }
            viewModel.check()
            viewModel.state.first { it.step is FreeSpaceStep.Offer }
            viewModel.confirm(RemovalMode.DELETE)
            viewModel.state.first { it.prompt != null }
            prompts.single().forEach { phone.remove(it) }
            stamps[media("3")] = checkNotNull(stamps[media("3")]).copy(generation = 9)
            viewModel.onPromptStarted()
            viewModel.onPromptResult(approved = true)
            viewModel.state.first { it.prompt != null }

            assertEquals(listOf(media("4")), prompts.last())
        }

    @Test
    fun onAndroid10AFileEditedBeforeItsTurnIsLeftAlone() =
        runTest {
            asksOnce = false
            listOf("1", "2").forEach { uploaded(it) }
            val removed = mutableListOf<String>()
            var approved = false
            singleRemoval = { uri ->
                removed += uri
                if (approved) {
                    phone.remove(uri)
                    SingleRemoval.Removed
                } else {
                    SingleRemoval.NeedsApproval { error("not used") }
                }
            }
            val viewModel = viewModel()
            backgroundScope.launch { viewModel.state.collect {} }
            viewModel.check()
            viewModel.state.first { it.step is FreeSpaceStep.Offer }
            viewModel.confirm(RemovalMode.DELETE)
            viewModel.state.first { it.prompt != null }
            approved = true
            stamps[media("2")] = checkNotNull(stamps[media("2")]).copy(generation = 9)
            viewModel.onPromptStarted()
            viewModel.onPromptResult(approved = true)

            val finished = viewModel.finished()
            assertEquals(1, finished.freed.removed)
            assertEquals(1, finished.freed.kept)
            assertEquals(listOf(media("1"), media("1")), removed)
            assertTrue(media("2") in phone)
        }

    @Test
    fun onAndroid10AFileIsAskedAboutOnlyOnceEvenIfTheSystemAsksAgain() =
        runTest {
            asksOnce = false
            uploaded("1")
            var tries = 0
            singleRemoval = {
                tries++
                SingleRemoval.NeedsApproval { error("not used") }
            }
            val viewModel = viewModel()
            backgroundScope.launch { viewModel.state.collect {} }
            viewModel.check()
            viewModel.state.first { it.step is FreeSpaceStep.Offer }
            viewModel.confirm(RemovalMode.DELETE)
            viewModel.state.first { it.prompt != null }
            viewModel.onPromptStarted()
            viewModel.onPromptResult(approved = true)

            val finished = viewModel.finished()
            assertEquals(2, tries)
            assertEquals(0, finished.freed.removed)
        }

    @Test
    fun onAndroid10TheApprovalIsAskedOnceAndThenTheFilesAreRemoved() =
        runTest {
            asksOnce = false
            listOf("1", "2").forEach { uploaded(it) }
            var approved = false
            var approvals = 0
            singleRemoval = { uri ->
                if (approved) {
                    phone.remove(uri)
                    SingleRemoval.Removed
                } else {
                    approvals++
                    SingleRemoval.NeedsApproval { error("not used") }
                }
            }
            val viewModel = viewModel()
            backgroundScope.launch { viewModel.state.collect {} }

            viewModel.check()
            viewModel.state.first { it.step is FreeSpaceStep.Offer }
            viewModel.confirm(RemovalMode.DELETE)
            viewModel.state.first { it.prompt != null }
            approved = true
            viewModel.onPromptStarted()
            viewModel.onPromptResult(approved = true)

            val finished = viewModel.state.first { it.step is FreeSpaceStep.Finished }.step as FreeSpaceStep.Finished
            assertEquals(1, approvals)
            assertEquals(2, finished.freed.removed)
            assertEquals(0, finished.freed.kept)
            assertEquals(listOf(true, true), dao.items.map { it.phoneCopyRemoved })
        }

    @Test
    fun onAndroid10ARefusedApprovalRemovesNothing() =
        runTest {
            asksOnce = false
            listOf("1", "2").forEach { uploaded(it) }
            val asked = mutableListOf<String>()
            singleRemoval = { uri ->
                asked += uri
                SingleRemoval.NeedsApproval { error("not used") }
            }
            val viewModel = viewModel()
            backgroundScope.launch { viewModel.state.collect {} }

            viewModel.check()
            viewModel.state.first { it.step is FreeSpaceStep.Offer }
            viewModel.confirm(RemovalMode.DELETE)
            viewModel.state.first { it.prompt != null }
            viewModel.onPromptStarted()
            viewModel.onPromptResult(approved = false)

            val finished = viewModel.state.first { it.step is FreeSpaceStep.Finished }.step as FreeSpaceStep.Finished
            assertEquals(0, finished.freed.removed)
            assertEquals(2, finished.freed.kept)
            assertEquals(1, asked.size)
            assertTrue(dao.items.none { it.phoneCopyRemoved })
            assertEquals(2, phone.size)
        }
}
