package app.fotobunker.upload.freespace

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
            override val canAskOnce = true

            override fun batchPrompt(
                uris: List<String>,
                mode: RemovalMode,
            ): SystemPrompt {
                prompts += uris
                return SystemPrompt { error("not used") }
            }

            override fun removeOne(uri: String) = SingleRemoval.Refused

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

    private fun viewModel(): FreeSpaceViewModel {
        val planner = FreeSpacePlanner(dao, media, removal, removal) { "media-$it" }
        return FreeSpaceViewModel(dao, planner, FreeSpaceSettlement(dao, removal), removal).also { it.filesPerPrompt = 2 }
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
}
