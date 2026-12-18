package app.fotobunker.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.fotobunker.library.ThumbnailCache
import app.fotobunker.session.SessionRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

enum class AuthState { Loading, SignedOut, SignedIn }

/** Follows the stored session, so a failed token refresh sends the person back to sign-in. */
@HiltViewModel
class AuthViewModel
    @Inject
    constructor(
        private val repository: SessionRepository,
        private val thumbnails: ThumbnailCache,
    ) : ViewModel() {
        val authState: StateFlow<AuthState> =
            repository.session
                // Signing out, or losing the session to a failed refresh, also empties the thumbnail caches.
                .onEach { if (it == null) viewModelScope.launch { clearThumbnails() } }
                .map { if (it == null) AuthState.SignedOut else AuthState.SignedIn }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AuthState.Loading)

        // Apart from the auth flow: a slow or failing disk clear must not delay SignedOut or end the flow.
        private suspend fun clearThumbnails() {
            try {
                thumbnails.clear()
            } catch (_: IOException) {
                // The cache folder is the system's to empty anyway.
            }
        }

        fun signOut() {
            viewModelScope.launch { repository.signOut() }
        }

        private companion object {
            const val STOP_TIMEOUT_MILLIS = 5_000L
        }
    }
