package app.fotobunker.library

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
import app.fotobunker.R
import app.fotobunker.theme.AppTheme
import app.fotobunker.theme.FotobunkerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real text measuring; the default mode gives text almost no width
class SelectionBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var clicked = ""

    private fun string(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    private val addToAlbum get() = string(R.string.album_add_title)
    private val moveToTrash get() = string(R.string.trash_selection_action)
    private val removeFromAlbum get() = string(R.string.album_remove_items)

    private fun show(
        count: Int,
        labels: List<String>,
        isFull: Boolean = false,
        fontScale: Float = 1f,
    ) {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                FotobunkerTheme(AppTheme.LIGHT) {
                    SelectionBar(count = count, isFull = isFull, onClear = { clicked = "clear" }) {
                        labels.forEach { label -> SelectionAction(label, onClick = { clicked = label }) }
                    }
                }
            }
        }
    }

    private fun assertOneRowInsideRoot(labels: List<String>) {
        val clear = composeRule.onNodeWithContentDescription("Clear selection").assertIsDisplayed().getUnclippedBoundsInRoot()
        val root = composeRule.onRoot().getUnclippedBoundsInRoot()
        labels.forEach { label ->
            val bounds = composeRule.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$label is cut off", bounds.right <= root.right)
            assertTrue("$label is not on the clear row", clear.top < bounds.bottom && bounds.top < clear.bottom)
        }
    }

    @Test
    fun `keeps the library actions on one row`() {
        val labels = listOf(addToAlbum, moveToTrash)
        show(count = 3, labels = labels)

        composeRule.onNodeWithText("3 selected").assertIsDisplayed()
        assertOneRowInsideRoot(labels)
    }

    @Test
    fun `keeps the album actions on one row`() {
        val labels = listOf(removeFromAlbum, moveToTrash)
        show(count = 3, labels = labels)

        assertOneRowInsideRoot(labels)
    }

    @Test
    fun `can fail - the old long remove label overflows at 411 dp`() {
        // "Remove from album" was the label that overflowed on the emulator; this proves the width check can fail.
        show(count = 3, labels = listOf("Remove from album", moveToTrash))

        val root = composeRule.onRoot().getUnclippedBoundsInRoot()
        val trash = composeRule.onNodeWithText(moveToTrash).getUnclippedBoundsInRoot()
        assertTrue("expected the actions to run past the screen edge", trash.right > root.right)
    }

    @Test
    fun `shows the limit note at the widest count without scrolling`() {
        show(count = MAX_SELECTION, labels = listOf(addToAlbum, moveToTrash), isFull = true)

        composeRule.onNodeWithText("5000 selected").assertIsDisplayed()
        composeRule.onNodeWithText("At most 5000 at a time.").assertIsDisplayed()
    }

    @Test
    fun `leaves the limit note out until the selection is full`() {
        show(count = 3, labels = listOf(addToAlbum, moveToTrash))

        assertEquals(0, composeRule.onAllNodesWithText("At most 5000 at a time.").fetchSemanticsNodes().size)
    }

    @Test
    fun `scrolls the actions into view and clicks them at a large font scale`() {
        show(count = MAX_SELECTION, labels = listOf(addToAlbum, moveToTrash), isFull = true, fontScale = 2f)

        val root = composeRule.onRoot().getUnclippedBoundsInRoot()
        val before = composeRule.onNodeWithText(moveToTrash).getUnclippedBoundsInRoot()
        assertTrue("expected the action to start past the screen edge", before.left > root.right)

        composeRule
            .onNodeWithText(moveToTrash)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(moveToTrash, clicked)
        composeRule.onNodeWithText("At most 5000 at a time.").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Clear selection").assertIsDisplayed().performClick()
        assertEquals("clear", clicked)
    }
}
