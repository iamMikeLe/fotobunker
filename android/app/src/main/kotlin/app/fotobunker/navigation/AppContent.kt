package app.fotobunker.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fotobunker.signin.SignInRoute
import app.fotobunker.theme.FotobunkerTheme
import app.fotobunker.theme.ThemeChoice
import app.fotobunker.theme.ThemeViewModel
import app.fotobunker.theme.resolve

/** Shows the sign-in screen or the main navigation, whichever the stored session calls for. */
@Composable
fun AppContent(
    viewModel: AuthViewModel = hiltViewModel(),
    themeViewModel: ThemeViewModel = hiltViewModel(),
) {
    val choice = themeViewModel.choice.collectAsStateWithLifecycle().value
    val authState = viewModel.authState.collectAsStateWithLifecycle().value
    val theme = (choice ?: ThemeChoice.SYSTEM).resolve(isSystemInDarkTheme())
    FotobunkerTheme(theme) {
        // The box stays until the saved theme is read, so the app never shows the wrong theme first.
        when (if (choice == null) AuthState.Loading else authState) {
            AuthState.Loading -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
            AuthState.SignedOut -> SignInRoute()
            AuthState.SignedIn -> MainNavigation(onSignOut = viewModel::signOut)
        }
    }
}
