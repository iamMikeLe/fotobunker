package app.fotobunker.albums

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme

/** Asks for an album name, for a new album or a rename. The name is checked here before it is sent. */
@Composable
fun AlbumNameDialog(
    @StringRes title: Int,
    @StringRes confirmLabel: Int,
    initialName: String,
    /** Why the last attempt failed on the server; shown under the field. */
    failure: AlbumFailure?,
    working: Boolean,
    onConfirm: (name: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FotobunkerTheme.colors
    var name by rememberSaveable { mutableStateOf(initialName) }
    var check by rememberSaveable { mutableStateOf<Int?>(null) }
    val localError =
        check?.let { stringResource(it) }
    AlertDialog(
        onDismissRequest = { if (!working) onDismiss() },
        containerColor = colors.surface,
        title = { Text(stringResource(title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        check = null
                    },
                    label = { Text(stringResource(R.string.album_name_label)) },
                    singleLine = true,
                    enabled = !working,
                    isError = localError != null || failure != null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                val message = localError ?: failure?.let { stringResource(it.messageRes()) }
                message?.let {
                    Text(
                        it,
                        Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (val result = checkAlbumName(name)) {
                        is AlbumNameCheck.Valid -> onConfirm(result.name)
                        AlbumNameCheck.Empty -> check = R.string.album_name_error_empty
                        AlbumNameCheck.TooLong -> check = R.string.album_name_error_long
                    }
                },
                enabled = !working,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            ) { Text(stringResource(confirmLabel)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !working, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.album_cancel), color = colors.accent)
            }
        },
    )
}
