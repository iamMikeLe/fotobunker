package app.fotobunker.admin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Connects the admin screen to its view model and shows the dialogs for adding a user, a password and a quota. */
@Composable
fun AdminRoute(
    onBack: () -> Unit,
    viewModel: AdminViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf<AdminUser?>(null) }
    var changingQuota by remember { mutableStateOf<AdminUser?>(null) }
    var removing by remember { mutableStateOf<AdminUser?>(null) }

    val problem = state.problemText()
    AdminScreen(
        state = state,
        onBack = onBack,
        onAddUser = {
            viewModel.dismissProblem()
            adding = true
        },
        onToggleDisabled = { viewModel.setDisabled(it.id, !it.isDisabled) },
        onResetPassword = {
            viewModel.dismissProblem()
            resetting = it
        },
        onChangeQuota = {
            viewModel.dismissProblem()
            changingQuota = it
        },
        onRemove = {
            viewModel.dismissProblem()
            removing = it
        },
        onRestore = { viewModel.restoreUser(it.id) },
        onDefaultPreset = viewModel::setDefaultPreset,
        onRetry = viewModel::refresh,
    )
    if (adding) {
        AddUserDialog(
            error = problem,
            onAdd = { username, password, quota -> viewModel.createUser(username, password, quota) { adding = false } },
            onDismiss = { adding = false },
        )
    }
    resetting?.let { user ->
        PasswordDialog(user.username, problem, onReset = { viewModel.resetPassword(user.id, it) { resetting = null } }, onDismiss = {
            resetting =
                null
        })
    }
    changingQuota?.let { user ->
        QuotaDialog(
            username = user.username,
            error = problem,
            currentGigabytes = user.quotaBytes?.let { quotaGigabytesText(it) }.orEmpty(),
            onSave = { viewModel.setQuota(user.id, it) { changingQuota = null } },
            onDismiss = { changingQuota = null },
        )
    }
    removing?.let { user ->
        RemoveUserDialog(
            username = user.username,
            error = problem,
            busy = user.id in state.busyUserIds,
            onConfirm = { viewModel.removeUser(user.id) { removing = null } },
            onDismiss = { removing = null },
        )
    }
}
