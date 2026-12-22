package app.fotobunker.library

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme

/** Asks before the selected photos and videos go to the trash, where they stay for 30 days. */
@Composable
fun TrashSelectionDialog(
    count: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FotobunkerTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(pluralStringResource(R.plurals.trash_selection_title, count, count)) },
        text = { Text(stringResource(R.string.trash_selection_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.trash_selection_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.trash_selection_cancel), color = colors.accent) }
        },
    )
}
