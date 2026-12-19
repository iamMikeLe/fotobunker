package app.fotobunker.admin

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.settings.BackHeader
import app.fotobunker.settings.ChoiceChips
import app.fotobunker.settings.SettingsSection
import app.fotobunker.settings.presetOptions
import app.fotobunker.theme.FotobunkerTheme
import java.time.Instant

/** The admin's view: server storage, the default preset and the users. State comes in, events go out. */
@Composable
fun AdminScreen(
    state: AdminUiState,
    onBack: () -> Unit,
    onAddUser: () -> Unit,
    onToggleDisabled: (AdminUser) -> Unit,
    onResetPassword: (AdminUser) -> Unit,
    onChangeQuota: (AdminUser) -> Unit,
    onRemove: (AdminUser) -> Unit,
    onRestore: (AdminUser) -> Unit,
    onDefaultPreset: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val problemMessage = state.problemText()
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { BackHeader(stringResource(R.string.title_admin), onBack) }
        problemMessage?.let { message ->
            item { Problem(message, retry = state.problem != AdminProblem.ADMINS_ONLY, onRetry = onRetry) }
        }
        if (state.problem == AdminProblem.ADMINS_ONLY) return@LazyColumn
        if (state.isLoading && state.users.isEmpty()) item { CircularProgressIndicator(color = FotobunkerTheme.colors.accent) }
        state.storage?.let { storage -> item { StorageSection(storage) } }
        state.defaultPreset?.let { preset -> item { DefaultPresetSection(preset, onDefaultPreset) } }
        item { UsersHeader(onAddUser) }
        items(state.users, key = { it.id }) { user ->
            UserCard(
                user,
                state.storage?.usedByUser?.get(user.id),
                user.id != state.currentUserId,
                onToggleDisabled,
                onResetPassword,
                onChangeQuota,
                onRemove,
            )
        }
        if (state.removedUsers.isNotEmpty()) {
            item {
                Text(
                    stringResource(R.string.admin_removed_users),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            item {
                Text(
                    stringResource(R.string.admin_removed_days_left_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(state.removedUsers, key = { it.id }) { user ->
                RemovedUserCard(
                    user,
                    state.storage?.usedByUser?.get(user.id),
                    Instant.now(),
                    busy = user.id in state.busyUserIds,
                    restoreFailure = state.restoreFailure?.takeIf { it.id == user.id },
                    onRestore = onRestore,
                )
            }
        }
    }
}

@Composable
internal fun AdminUiState.problemText(): String? =
    when {
        problem == AdminProblem.ADMINS_ONLY -> stringResource(R.string.admin_error_admins_only)
        problem == AdminProblem.CONFLICT -> stringResource(R.string.admin_error_conflict)
        problem == AdminProblem.INVALID -> stringResource(R.string.admin_error_invalid)
        problem == AdminProblem.SERVER -> stringResource(R.string.admin_error_server)
        unreachable -> stringResource(R.string.admin_error_unreachable)
        else -> null
    }

@Composable
private fun Problem(
    message: String,
    retry: Boolean,
    onRetry: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(FotobunkerTheme.cardShape)
            .background(FotobunkerTheme.colors.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        if (retry) {
            TextButton(onClick = onRetry, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.library_retry)) }
        }
    }
}

@Composable
private fun StorageSection(storage: ServerStorage) {
    val context = LocalContext.current
    val colors = FotobunkerTheme.colors
    val fraction = if (storage.totalBytes > 0) storage.usedBytes.toFloat() / storage.totalBytes else 0f
    SettingsSection(stringResource(R.string.admin_server_storage)) {
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(
                    R.string.library_storage_used_of_quota,
                    Formatter.formatShortFileSize(context, storage.usedBytes),
                    Formatter.formatShortFileSize(context, storage.totalBytes),
                ),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(FotobunkerTheme.trackShape)
                    .background(colors.track),
            ) {
                Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(colors.accent))
            }
        }
    }
}

@Composable
private fun DefaultPresetSection(
    selected: String,
    onSelect: (String) -> Unit,
) {
    SettingsSection(stringResource(R.string.admin_default_preset)) {
        ChoiceChips(
            options = presetOptions(),
            selected = selected,
            onSelect = onSelect,
        )
    }
}

@Composable
private fun UsersHeader(onAddUser: () -> Unit) {
    val colors = FotobunkerTheme.colors
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.admin_users),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Button(
            onClick = onAddUser,
            Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
        ) { Text(stringResource(R.string.admin_add_user)) }
    }
}

@Composable
private fun UserCard(
    user: AdminUser,
    usedBytes: Long?,
    canRemove: Boolean,
    onToggleDisabled: (AdminUser) -> Unit,
    onResetPassword: (AdminUser) -> Unit,
    onChangeQuota: (AdminUser) -> Unit,
    onRemove: (AdminUser) -> Unit,
) {
    val context = LocalContext.current
    val used = Formatter.formatShortFileSize(context, usedBytes ?: 0)
    val usage =
        user.quotaBytes?.let { stringResource(R.string.library_storage_used_of_quota, used, Formatter.formatShortFileSize(context, it)) }
            ?: stringResource(R.string.admin_used_no_limit, used)
    val status =
        listOfNotNull(
            if (user.isAdmin) stringResource(R.string.admin_role_admin) else null,
            if (user.isDisabled) stringResource(R.string.admin_disabled) else null,
            usage,
        ).joinToString(" · ")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(FotobunkerTheme.cardShape)
            .background(FotobunkerTheme.colors.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            user.username,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val accent = FotobunkerTheme.colors.accent
            TextButton(onClick = { onToggleDisabled(user) }, Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (user.isDisabled) R.string.admin_enable else R.string.admin_disable), color = accent)
            }
            TextButton(onClick = { onResetPassword(user) }, Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.admin_reset_password), color = accent)
            }
            TextButton(onClick = { onChangeQuota(user) }, Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.admin_change_quota), color = accent)
            }
            if (canRemove) {
                TextButton(onClick = { onRemove(user) }, Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.admin_remove_user), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
