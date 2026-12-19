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
import kotlinx.coroutines.test.resetMain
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

            override fun stateOf(uri: String) = if (uri in phone) PhoneFileState.PRESENT else PhoneFileState.GONE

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

    // The app is ended during the system prompt; the screen comes back with a new view model and the same saved state.
    private suspend fun TestScope.promptOpenFor(
        saved: SavedStateHandle,
        names: List<String>,
        filesPerPrompt: Int = 2,
    ): List<String> {
        names.forEach { uploaded(it) }
        val first = viewModel(saved).also { it.filesPerPrompt = filesPerPrompt }
        backgroundScope.launch { first.state.collect {} }
        first.check()
        first.state.first { it.step is FreeSpaceStep.Offer }
        first.confirm(RemovalMode.DELETE)
        first.state.first { it.prompt != null }
        return prompts.single()
    }

    private fun TestScope.restored(saved: SavedStateHandle): FreeSpaceViewModel =
        viewModel(saved).also { backgroundScope.launch { it.state.collect {} } }

    @Test
    fun afterTheAppIsRestoredDuringThePromptTheResultCountsTheFilesThatWereRemoved() =
        runTest {
            val saved = SavedStateHandle()
            val asked = promptOpenFor(saved, listOf("1", "2"))
            asked.forEach { phone.remove(it) }

            val restored = restored(saved)
            restored.state.first { it.step is FreeSpaceStep.Removing }
            restored.onPromptResult(approved = true)

            val finished = restored.state.first { it.step is FreeSpaceStep.Finished }.step as FreeSpaceStep.Finished
            assertEquals(2, finished.freed.removed)
            assertEquals(0, finished.freed.kept)
            assertEquals(listOf(true, true), dao.items.map { it.phoneCopyRemoved })
        }

    @Test
    fun afterTheAppIsRestoredARefusedPromptRemovesNothing() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, listOf("1", "2"))

            val restored = restored(saved)
            restored.onPromptResult(approved = false)

            val finished = restored.state.first { it.step is FreeSpaceStep.Finished }.step as FreeSpaceStep.Finished
            assertEquals(0, finished.freed.removed)
            assertEquals(2, finished.freed.kept)
            assertTrue(dao.items.none { it.phoneCopyRemoved })
        }

    @Test
    fun afterTheAppIsRestoredTheNextBatchIsAskedForAndAFileNoLongerConfirmedIsLeftOut() =
        runTest {
            val saved = SavedStateHandle()
            val first = promptOpenFor(saved, listOf("1", "2", "3", "4"))
            first.forEach { phone.remove(it) }
            // The row of the fourth file stopped being a finished upload while the app was gone.
            dao.update(dao.items.last().copy(status = UploadStatus.FAILED))

            val restored = restored(saved)
            restored.onPromptResult(approved = true)
            restored.state.first { it.prompt != null }
            assertEquals(listOf("content://media/external/images/media/3"), prompts.last())
            phone.remove(prompts.last().single())
            restored.onPromptStarted()
            restored.onPromptResult(approved = true)

            val finished = restored.state.first { it.step is FreeSpaceStep.Finished }.step as FreeSpaceStep.Finished
            assertEquals(3, finished.freed.removed)
            assertEquals(listOf(true, true, true, false), dao.items.map { it.phoneCopyRemoved })
            assertTrue(prompts.flatten().none { it.endsWith("/4") })
        }

    @Test
    fun theSavedStateForAThousandFilesHoldsOnlyTheirIds() =
        runTest {
            val saved = SavedStateHandle()
            promptOpenFor(saved, (1..1000).map { it.toString() }, filesPerPrompt = 500)

            val values = saved.keys().mapNotNull { saved.get<Any>(it) }
            assertTrue(values.all { it is LongArray || it is Int || it is String })
            assertTrue(values.filterIsInstance<LongArray>().sumOf { it.size } <= 1000)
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
