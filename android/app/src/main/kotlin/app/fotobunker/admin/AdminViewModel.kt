package app.fotobunker.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.fotobunker.api.ApiClientFactory
import app.fotobunker.session.AuthenticatedApi
import app.fotobunker.session.SessionStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class AdminUiState(
    val isLoading: Boolean = true,
    /** The users who can sign in or are disabled. */
    val users: List<AdminUser> = emptyList(),
    /** The users in the bin, with the days left before they are deleted. */
    val removedUsers: List<AdminUser> = emptyList(),
    val storage: ServerStorage? = null,
    val defaultPreset: String? = null,
    /** Why the last request failed; null when it worked. [AdminProblem.ADMINS_ONLY] hides everything else. */
    val problem: AdminProblem? = null,
    /** The request did not reach the server. */
    val unreachable: Boolean = false,
    /** Users with a remove or restore request on its way; their buttons wait. */
    val busyUserIds: Set<UUID> = emptySet(),
    /** The removed user whose last restore failed, so the message sits at their card. */
    val restoreFailure: RestoreFailure? = null,
    /** The signed-in admin, who cannot remove their own account. */
    val currentUserId: UUID? = null,
)

/** A restore that did not work: [overdue] when the server refused it (the 30 days may be over), else the request did not get through. */
data class RestoreFailure(
    val id: UUID,
    val overdue: Boolean,
)

@HiltViewModel
class AdminViewModel
    @Inject
    constructor(
        private val repository: AdminRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AdminUiState())
        val state: StateFlow<AdminUiState> = mutableState.asStateFlow()

        init {
            refresh()
        }

        fun refresh() {
            mutableState.update { it.copy(isLoading = true) }
            viewModelScope.launch { load() }
        }

        private suspend fun load() {
            mutableState.update { it.copy(isLoading = true) }
            run {
                try {
                    val users = repository.users()
                    val currentUserId = repository.currentUserId()
                    val (removed, active) = users.partition { it.isRemoved }
                    mutableState.update {
                        it.copy(
                            users = active,
                            removedUsers = removed,
                            problem = null,
                            unreachable = false,
                            currentUserId = currentUserId,
                        )
                    }
                    // The storage and the default are extras: a failure there leaves the users on screen.
                    val storage = runCatchingIo { repository.storage() }
                    val preset = runCatchingIo { repository.defaultPreset() }
                    mutableState.update { it.copy(storage = storage ?: it.storage, defaultPreset = preset ?: it.defaultPreset) }
                } catch (error: IOException) {
                    fail(error)
                }
                mutableState.update { it.copy(isLoading = false) }
            }
        }

        /** Adds the user; [onDone] runs only when the server accepted it. */
        fun createUser(
            username: String,
            password: String,
            quotaBytes: Long?,
            onDone: () -> Unit,
        ) = change(onDone) { repository.createUser(username, password, quotaBytes) }

        fun setDisabled(
            id: UUID,
            disabled: Boolean,
        ) = change { repository.setDisabled(id, disabled) }

        fun resetPassword(
            id: UUID,
            password: String,
            onDone: () -> Unit,
        ) = change(onDone) { repository.resetPassword(id, password) }

        fun setQuota(
            id: UUID,
            quotaBytes: Long?,
            onDone: () -> Unit,
        ) = change(onDone) { repository.setQuota(id, quotaBytes) }

        /** Moves the user to the bin; [onDone] runs only when the server accepted it. */
        fun removeUser(
            id: UUID,
            onDone: () -> Unit,
        ) = changeUser(id, onDone) { repository.removeUser(id) }

        fun restoreUser(id: UUID) = changeUser(id, restore = true) { repository.restoreUser(id) }

        fun setDefaultPreset(name: String) {
            viewModelScope.launch {
                try {
                    val preset = repository.setDefaultPreset(name)
                    mutableState.update { it.copy(defaultPreset = preset, problem = null, unreachable = false) }
                } catch (error: IOException) {
                    fail(error)
                }
            }
        }

        fun dismissProblem() {
            mutableState.update { it.copy(problem = null, unreachable = false, restoreFailure = null) }
        }

        private fun change(
            onDone: () -> Unit = {},
            request: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                try {
                    request()
                    onDone()
                    refresh()
                } catch (error: IOException) {
                    fail(error)
                }
            }
        }

        /** A request for one user; a second tap while it runs sends nothing. */
        private fun changeUser(
            id: UUID,
            onDone: () -> Unit = {},
            restore: Boolean = false,
            request: suspend () -> Unit,
        ) {
            if (id in mutableState.value.busyUserIds) return
            mutableState.update { it.copy(busyUserIds = it.busyUserIds + id, restoreFailure = null) }
            viewModelScope.launch {
                try {
                    request()
                    onDone()
                    // The user stays busy until the list is current, so a tap on a stale card sends nothing.
                    load()
                } catch (error: IOException) {
                    val request = error as? AdminRequestException
                    if (restore && request?.problem != AdminProblem.ADMINS_ONLY) {
                        // The message sits at the user's card; a lost connection is also told at the top.
                        val overdue = request?.problem == AdminProblem.CONFLICT
                        mutableState.update { it.copy(restoreFailure = RestoreFailure(id, overdue)) }
                        if (!overdue) fail(error)
                    } else {
                        fail(error)
                    }
                } finally {
                    mutableState.update { it.copy(busyUserIds = it.busyUserIds - id) }
                }
            }
        }

        private fun fail(error: IOException) {
            mutableState.update {
                val request = error as? AdminRequestException
                // A 403 means the person is no admin: the old lists are dropped so nothing of the admin screen is left.
                if (request?.problem == AdminProblem.ADMINS_ONLY) {
                    AdminUiState(isLoading = false, problem = AdminProblem.ADMINS_ONLY)
                } else {
                    it.copy(problem = request?.problem, unreachable = request == null)
                }
            }
        }

        private suspend fun <T> runCatchingIo(block: suspend () -> T): T? =
            try {
                block()
            } catch (_: IOException) {
                null
            }
    }

@Module
@InstallIn(SingletonComponent::class)
object AdminModule {
    @Provides
    @Singleton
    fun provideAdminRepository(
        @AuthenticatedApi factory: ApiClientFactory,
        store: SessionStore,
    ): AdminRepository = AdminRepository(factory, store)
}
