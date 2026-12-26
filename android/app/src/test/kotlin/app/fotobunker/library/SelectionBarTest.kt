package app.fotobunker.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import app.fotobunker.theme.AppTheme
import app.fotobunker.theme.FotobunkerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SelectionBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var clicked = ""

    private fun show(
        count: Int,
        isFull: Boolean = false,
        fontScale: Float = 1f,
    ) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                FotobunkerTheme(AppTheme.LIGHT) { Bar(count, isFull) }
            }
        }
    }

    @Composable
    private fun Bar(
        count: Int,
        isFull: Boolean,
    ) {
        SelectionBar(count = count, isFull = isFull, onClear = { clicked = "clear" }) {
            SelectionAction("Add to album", onClick = { clicked = "add" })
            SelectionAction("Move to trash", onClick = { clicked = "trash" })
        }
    }

    @Test
    fun `shows the count and keeps clear and both actions on one row`() {
        show(count = 3)

        composeRule.onNodeWithText("3 selected").assertIsDisplayed()
        val clear = composeRule.onNodeWithContentDescription("Clear selection").assertIsDisplayed().getUnclippedBoundsInRoot()
        val add = composeRule.onNodeWithText("Add to album").assertIsDisplayed().getUnclippedBoundsInRoot()
        val trash = composeRule.onNodeWithText("Move to trash").assertIsDisplayed().getUnclippedBoundsInRoot()
        val root = composeRule.onRoot().getUnclippedBoundsInRoot()

        assertTrue("actions are cut off", trash.right <= root.right)
        assertSameRow(clear.top, clear.bottom, add.top, add.bottom)
        assertSameRow(add.top, add.bottom, trash.top, trash.bottom)
    }

    @Test
    fun `shows the limit note at the widest count without scrolling`() {
        show(count = MAX_SELECTION, isFull = true)

        composeRule.onNodeWithText("5000 selected").assertIsDisplayed()
        composeRule.onNodeWithText("At most 5000 at a time.").assertIsDisplayed()
    }

    @Test
    fun `leaves the limit note out until the selection is full`() {
        show(count = 3)

        assertEquals(0, composeRule.onAllNodesWithText("At most 5000 at a time.").fetchSemanticsNodes().size)
    }

    @Test
    fun `scrolls the actions into view and clicks them at a large font scale`() {
        show(count = MAX_SELECTION, isFull = true, fontScale = 2f)

        composeRule
            .onNodeWithText("Move to trash")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals("trash", clicked)
        composeRule.onNodeWithText("At most 5000 at a time.").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Clear selection").assertIsDisplayed().performClick()
        assertEquals("clear", clicked)
    }

    private fun assertSameRow(
        topA: Dp,
        bottomA: Dp,
        topB: Dp,
        bottomB: Dp,
    ) {
        assertTrue("not on the same row", topA < bottomB && topB < bottomA)
    }
}
