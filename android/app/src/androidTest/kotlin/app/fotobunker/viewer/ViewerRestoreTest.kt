package app.fotobunker.viewer

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.media3.datasource.DataSource
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.test.platform.app.InstrumentationRegistry
import app.fotobunker.R
import app.fotobunker.library.TimelineItem
import coil3.ImageLoader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

// Instrumented tests run on dex, which does not allow spaces in names, so these are camelCase.
// Each photo is on its own day, so the date in the top bar says which photo is on screen. Rebuilding the screen with
// StateRestorationTester is what a rotation does to the saved state; a list that starts over is what a process restart does.
class ViewerRestoreTest {
    @get:Rule val rule = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val ended = LoadStates(LoadState.NotLoading(false), LoadState.NotLoading(true), LoadState.NotLoading(true))
    private val deleted = mutableListOf<String>()

    private fun item(n: Int) = TimelineItem("id$n", false, Instant.parse("2026-03-%02dT12:00:00Z".format(n + 1)), "UTC", null)

    private fun dateOf(n: Int) = viewerInfo(item(n), ZoneId.systemDefault(), Locale.getDefault()).date

    private fun listOfItems(vararg skipped: Int) = (0..19).filter { it !in skipped }.map(::item)

    private fun start(
        id: String,
        items: Flow<PagingData<TimelineItem>> = MutableStateFlow(PagingData.from(listOfItems(), ended)),
    ): StateRestorationTester {
        val tester = StateRestorationTester(rule)
        val loader = ImageLoader(context)
        tester.setContent {
            ViewerScreen(
                startId = id,
                items = items.collectAsLazyPagingItems(),
                state = ViewerUiState(serverAddress = "http://localhost:1"),
                imageLoader = loader,
                dataSourceFactory = DataSource.Factory { error("no video in these tests") },
                videoResume = { null },
                onVideoResume = { _, _ -> },
                onDelete = { deleted += it },
                onDismissDeleteFailure = {},
                onClose = {},
            )
        }
        rule.waitForIdle()
        return tester
    }

    private fun showing(n: Int) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(dateOf(n))).fetchSemanticsNodes().isNotEmpty() }

    private fun pager() = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)

    private fun swipe(forward: Boolean) {
        rule.onNode(pager()).performTouchInput { if (forward) swipeLeft() else swipeRight() }
        rule.waitForIdle()
    }

    private fun dialogCount() = rule.onAllNodes(isDialog()).fetchSemanticsNodes().size

    @Test
    fun swipeRotateSwipeBackRotateStaysOnTheShownPhoto() {
        val tester = start("id5")
        showing(5)
        swipe(true)
        swipe(true)
        showing(7)
        tester.emulateSavedInstanceStateRestore()
        showing(7)
        swipe(false)
        swipe(false)
        showing(5)
        tester.emulateSavedInstanceStateRestore()
        showing(5)
    }

    @Test
    fun infoPanelStaysOpenAfterSwipeAndRotation() {
        val tester = start("id5")
        rule.onNodeWithText(context.getString(R.string.viewer_info)).performClick()
        swipe(true)
        tester.emulateSavedInstanceStateRestore()
        showing(6)
        rule.onNodeWithText(context.getString(R.string.viewer_info_hide)).assertIsDisplayed()
    }

    @Test
    fun deleteDialogStaysForItsPhotoAndNotOnAnother() {
        val tester = start("id5")
        swipe(true)
        swipe(true)
        rule.onNodeWithText(context.getString(R.string.viewer_delete)).performClick()
        tester.emulateSavedInstanceStateRestore()
        showing(7)
        rule.onNodeWithText(context.getString(R.string.viewer_delete_cancel)).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.viewer_delete_cancel)).performClick()
        rule.waitForIdle()
        swipe(false)
        swipe(false)
        tester.emulateSavedInstanceStateRestore()
        showing(5)
        assertEquals(0, dialogCount())
    }

    @Test
    fun confirmingTheRestoredDialogDeletesThePhotoItWasOpenedFor() {
        val tester = start("id5")
        swipe(true)
        rule.onNodeWithText(context.getString(R.string.viewer_delete)).performClick()
        tester.emulateSavedInstanceStateRestore()
        rule.onNodeWithText(context.getString(R.string.viewer_delete_confirm)).performClick()
        rule.waitForIdle()
        assertEquals(listOf("id6"), deleted)
    }

    @Test
    fun deleteDialogClosesWhenItsPhotoIsGone() {
        val flow = MutableStateFlow(PagingData.from(listOfItems(), ended))
        start("id5", flow)
        rule.onNodeWithText(context.getString(R.string.viewer_delete)).performClick()
        assertEquals(1, dialogCount())
        flow.value = PagingData.from(listOfItems(5), ended)
        rule.waitForIdle()
        showing(6)
        assertEquals(0, dialogCount())
    }

    @Test
    fun aDeletedPhotoGivesWayToItsNeighbourAfterRotation() {
        val flow = MutableStateFlow(PagingData.from(listOfItems(), ended))
        val tester = start("id5", flow)
        swipe(true)
        flow.value = PagingData.from(listOfItems(6), ended)
        showing(7)
        tester.emulateSavedInstanceStateRestore()
        showing(7)
    }

    private class NumberedSource(
        val failFirstLoadAt: Int? = null,
    ) : PagingSource<Int, TimelineItem>() {
        var failed = false

        override fun getRefreshKey(state: PagingState<Int, TimelineItem>): Int? = null

        override suspend fun load(params: LoadParams<Int>): LoadResult<Int, TimelineItem> {
            val start = params.key ?: 0
            if (start == failFirstLoadAt && !failed) {
                failed = true
                return LoadResult.Error(IOException("offline"))
            }
            val end = minOf(start + params.loadSize, 20)
            val page =
                (start until end).map {
                    TimelineItem("id$it", false, Instant.parse("2026-03-%02dT12:00:00Z".format(it + 1)), "UTC", null)
                }
            return LoadResult.Page(page, null, if (end >= 20) null else end)
        }
    }

    private fun pagedFlow(source: () -> PagingSource<Int, TimelineItem>) =
        Pager(
            PagingConfig(pageSize = 5, initialLoadSize = 5, prefetchDistance = 1, enablePlaceholders = false),
            pagingSourceFactory = source,
        ).flow

    @Test
    fun aPhotoOnALaterPageIsFoundAfterTheListStartsOver() {
        val tester = start("id12", pagedFlow { NumberedSource() })
        showing(12)
        tester.emulateSavedInstanceStateRestore()
        showing(12)
    }

    @Test
    fun aPageThatFailsShowsTheErrorOverNothingElseAndRetryContinues() {
        val source = NumberedSource(failFirstLoadAt = 5)
        start("id4", pagedFlow { source })
        showing(4)
        val title = context.getString(R.string.library_error_title)
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty() }
        showing(4) // the photo on screen is still there
        rule.onNodeWithText(context.getString(R.string.library_retry)).performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText(title)).fetchSemanticsNodes().isEmpty() }
        assertTrue(source.failed)
    }
}
