package app.fotobunker.viewer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

data class ViewerUiState(
    /** Where images and videos come from; null until the sign-in is read. */
    val serverAddress: String? = null,
    val deleting: Boolean = false,
    /** The id of the item whose delete failed, so the screen can say so; cleared when dismissed. */
    val deleteFailed: String? = null,
)

/** Where a video was when the screen was rebuilt, and whether it was playing. */
data class VideoResume(
    val positionMillis: Long,
    val playing: Boolean,
)

@HiltViewModel
class ViewerViewModel
    @Inject
    constructor(
        private val gateway: ViewerGateway,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(ViewerUiState())
        val state: StateFlow<ViewerUiState> = mutableState.asStateFlow()

        init {
            viewModelScope.launch {
                val address =
                    try {
                        gateway.serverAddress()
                    } catch (_: IOException) {
                        null
                    }
                mutableState.update { it.copy(serverAddress = address) }
            }
        }

        /** Moves [id] to the trash, then tells [onDeleted] so the screen can move on to the next item. */
        fun delete(
            id: String,
            onDeleted: (String) -> Unit,
        ) {
            if (mutableState.value.deleting) return
            mutableState.update { it.copy(deleting = true, deleteFailed = null) }
            viewModelScope.launch {
                try {
                    gateway.delete(id)
                    videoResumes.remove(id)
                    mutableState.update { it.copy(deleting = false) }
                    onDeleted(id)
                } catch (_: IOException) {
                    mutableState.update { it.copy(deleting = false, deleteFailed = id) }
                }
            }
        }

        // Kept per video id so each video resumes on its own after a rotation; it holds numbers only, never a player.
        private val videoResumes = mutableMapOf<String, VideoResume>()

        fun videoResume(id: String): VideoResume? = videoResumes[id]

        /** Remembers where video [id] was, or forgets it when [resume] is null. */
        fun saveVideoResume(
            id: String,
            resume: VideoResume?,
        ) {
            if (resume == null) videoResumes.remove(id) else videoResumes[id] = resume
        }

        fun dismissDeleteFailure() = mutableState.update { it.copy(deleteFailed = null) }
    }
