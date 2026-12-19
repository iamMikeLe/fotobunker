package app.fotobunker.admin

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme
import java.time.Instant

/** The "Removed users" list: who is in the bin, how many days are left, and a way back. */
@Composable
internal fun RemovedUserCard(
    user: AdminUser,
    usedBytes: Long?,
    now: Instant,
    busy: Boolean,
    restoreFailed: Boolean,
    onRestore: (AdminUser) -> Unit,
) {
    val context = LocalContext.current
    val days = user.deletesAt?.let { daysLeftInBin(it, now) } ?: 0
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
        Text(
            listOf(
                pluralStringResource(R.plurals.trash_days_left, days, days),
                Formatter.formatShortFileSize(context, usedBytes ?: 0),
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (restoreFailed) {
            Text(
                stringResource(R.string.admin_restore_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (days > 0) {
            TextButton(onClick = { onRestore(user) }, Modifier.heightIn(min = 48.dp), enabled = !busy) {
                Text(stringResource(R.string.admin_restore), color = FotobunkerTheme.colors.accent)
            }
        } else {
            Text(
                stringResource(R.string.admin_removed_being_deleted),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Asks before a user goes to the bin, and says what happens to them and for how long. */
@Composable
fun RemoveUserDialog(
    username: String,
    error: String?,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.admin_remove_user_title, username)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.admin_remove_user_body, username))
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, Modifier.heightIn(min = 48.dp), enabled = !busy) {
                Text(stringResource(R.string.admin_remove_user), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
