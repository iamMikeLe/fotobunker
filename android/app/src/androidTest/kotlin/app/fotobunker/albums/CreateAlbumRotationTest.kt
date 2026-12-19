package app.fotobunker.albums

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import app.fotobunker.R
import app.fotobunker.theme.AppTheme
import app.fotobunker.theme.FotobunkerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

// Instrumented tests run on dex, which does not allow spaces in names, so these are camelCase.
class CreateAlbumRotationTest {
    @get:Rule
    val rule = createComposeRule()

    private val title = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.album_create_title)

    // Stands in for the view model, which a rotation keeps.
    private val viewModelState = mutableStateOf(AlbumsUiState(creating = true))
    private var handled = 0

    private fun show(tester: StateRestorationTester) =
        tester.setContent {
            var open by rememberSaveable { mutableStateOf(true) }
            FotobunkerTheme(AppTheme.LIGHT) {
                CreateAlbumDialogHost(
                    open = open,
                    state = viewModelState.value,
                    onCreate = {},
                    onCreatedHandled = { handled += 1 },
                    onClose = { open = false },
                )
            }
        }

    @Test
    fun theDialogClosesWhenTheAlbumWasCreatedWhileThePhoneRotated() {
        val tester = StateRestorationTester(rule)
        show(tester)
        rule.onNodeWithText(title).assertExists()

        tester.emulateSavedInstanceStateRestore()
        rule.onNodeWithText(title).assertExists()
        viewModelState.value = AlbumsUiState(created = true)
        rule.waitForIdle()

        rule.onNodeWithText(title).assertDoesNotExist()
        assertEquals(1, handled)
    }

    @Test
    fun theDialogStaysOpenAfterRotationWhenCreatingFailed() {
        val tester = StateRestorationTester(rule)
        show(tester)

        tester.emulateSavedInstanceStateRestore()
        viewModelState.value = AlbumsUiState(createFailure = AlbumFailure.Server)
        rule.waitForIdle()

        rule.onNodeWithText(title).assertExists()
        assertEquals(0, handled)
    }
}
