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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme
import java.time.Instant

/** A text button in [color] that turns to the theme's disabled grey while it waits. */
@Composable
private fun actionColors(color: Color) =
    ButtonDefaults.textButtonColors(
        contentColor = color,
        disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_ALPHA),
    )

private const val DISABLED_ALPHA = 0.38f

/** The "Removed users" list: who is in the bin, how many days are left, and a way back. */
@Composable
internal fun RemovedUserCard(
    user: AdminUser,
    usedBytes: Long?,
    now: Instant,
    busy: Boolean,
    restoreFailure: RestoreFailure?,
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
        if (restoreFailure != null) {
            Text(
                stringResource(if (restoreFailure.overdue) R.string.admin_restore_failed else R.string.admin_restore_failed_offline),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (days > 0) {
            TextButton(
                onClick = { onRestore(user) },
                Modifier.heightIn(min = 48.dp),
                enabled = !busy,
                colors = actionColors(FotobunkerTheme.colors.accent),
            ) {
                Text(stringResource(R.string.admin_restore))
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
        title = { Text(stringResource(R.string.admin_remove_user_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.admin_remove_user_body, username))
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                Modifier.heightIn(min = 48.dp),
                enabled = !busy,
                colors = actionColors(MaterialTheme.colorScheme.error),
            ) {
                Text(stringResource(R.string.admin_remove_user))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}
