package app.fotobunker.signin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.fotobunker.session.SessionRepository
import app.fotobunker.session.SignInResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SignInUiState(
    val serverAddress: String = "",
    val username: String = "",
    val password: String = "",
    val isSigningIn: Boolean = false,
    val failure: SignInResult.Failure? = null,
) {
    val canSubmit: Boolean
        get() = !isSigningIn && serverAddress.isNotBlank() && username.isNotBlank() && password.isNotEmpty()
}

/** Holds the form. A successful sign-in needs no event: the stored session switches the app to the library. */
@HiltViewModel
class SignInViewModel
    @Inject
    constructor(
        private val repository: SessionRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(SignInUiState())
        val state: StateFlow<SignInUiState> = mutableState.asStateFlow()

        fun onServerAddressChange(value: String) = mutableState.update { it.copy(serverAddress = value, failure = null) }

        fun onUsernameChange(value: String) = mutableState.update { it.copy(username = value, failure = null) }

        fun onPasswordChange(value: String) = mutableState.update { it.copy(password = value, failure = null) }

        fun submit() {
            val form = state.value
            if (!form.canSubmit) return
            mutableState.update { it.copy(isSigningIn = true, failure = null) }
            viewModelScope.launch {
                val result = repository.signIn(form.serverAddress, form.username.trim(), form.password)
                mutableState.update {
                    // The password is not kept once it has been used; the server and username stay.
                    it.copy(
                        isSigningIn = false,
                        failure = result as? SignInResult.Failure,
                        password = if (result is SignInResult.Success) "" else it.password,
                    )
                }
            }
        }
    }
