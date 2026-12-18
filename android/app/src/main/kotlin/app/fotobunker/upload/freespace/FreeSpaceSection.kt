package app.fotobunker.upload.freespace

import android.app.Activity
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme

/** The "Free up space" card on the Upload screen, with the system prompt and the messages around it. */
@Composable
fun FreeSpaceSection(
    modifier: Modifier = Modifier,
    viewModel: FreeSpaceViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            viewModel.onPromptResult(result.resultCode == Activity.RESULT_OK)
        }
    LaunchedEffect(state.prompt) {
        state.prompt?.let {
            viewModel.onPromptStarted()
            launcher.launch(IntentSenderRequest.Builder(it).build())
        }
    }
    val step = state.step
    if (state.totals.count > 0 || step !is FreeSpaceStep.Idle) {
        FreeSpaceCard(state.totals, step, onStart = viewModel::check, onCancel = viewModel::dismiss, modifier = modifier)
    }
    FreeSpaceDialog(step, onConfirm = viewModel::confirm, onDismiss = viewModel::dismiss)
}

@Composable
private fun FreeSpaceCard(
    totals: FreeableTotals,
    step: FreeSpaceStep,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier,
) {
    val colors = FotobunkerTheme.colors
    val context = LocalContext.current
    Column(
        modifier
            .fillMaxWidth()
            .clip(FotobunkerTheme.cardShape)
            .background(colors.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.free_space_title), style = MaterialTheme.typography.titleSmall, color = colors.text)
        Text(
            pluralStringResource(
                R.plurals.free_space_summary,
                totals.count,
                totals.count,
                Formatter.formatShortFileSize(context, totals.bytes),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textMuted,
        )
        Text(stringResource(R.string.free_space_smaller_note), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        if (step is FreeSpaceStep.Checking) {
            Text(
                stringResource(R.string.free_space_checking, step.percent),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.text,
            )
            TextButton(onClick = onCancel, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.free_space_cancel)) }
        } else {
            Button(
                onClick = onStart,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
            ) { Text(stringResource(R.string.free_space_action)) }
        }
    }
}

/** The yes/no after the check, and the plain result after the system prompt. */
@Composable
private fun FreeSpaceDialog(
    step: FreeSpaceStep,
    onConfirm: (RemovalMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = FotobunkerTheme.colors
    when (step) {
        is FreeSpaceStep.Offer ->
            AlertDialog(
                onDismissRequest = onDismiss,
                containerColor = colors.surface,
                titleContentColor = colors.text,
                textContentColor = colors.textMuted,
                title = { Text(stringResource(R.string.free_space_confirm_title)) },
                text = {
                    // Scrolls, so a large font or a narrow screen never cuts the explanation off.
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            pluralStringResource(
                                R.plurals.free_space_confirm_body,
                                step.ready.items.size,
                                step.ready.items.size,
                                Formatter.formatShortFileSize(context, step.ready.bytes),
                            ),
                        )
                        Text(stringResource(R.string.free_space_smaller_note))
                        if (step.ready.skipped > 0) {
                            Text(pluralStringResource(R.plurals.free_space_skipped, step.ready.skipped, step.ready.skipped))
                        }
                        if (step.ready.redacted > 0) Text(stringResource(R.string.free_space_needs_location))
                        if (step.canTrash) Text(stringResource(R.string.free_space_trash_note))
                    }
                },
                confirmButton = {
                    TextButton(onClick = { onConfirm(RemovalMode.DELETE) }, Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.free_space_delete))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.free_space_cancel)) }
                    if (step.canTrash) {
                        TextButton(onClick = { onConfirm(RemovalMode.TRASH) }, Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.free_space_trash))
                        }
                    }
                },
            )
        is FreeSpaceStep.NothingToFree ->
            MessageDialog(
                when {
                    step.redacted > 0 -> stringResource(R.string.free_space_needs_location)
                    step.skipped > 0 -> pluralStringResource(R.plurals.free_space_none_skipped, step.skipped, step.skipped)
                    else -> stringResource(R.string.free_space_none)
                },
                onDismiss,
            )
        FreeSpaceStep.ServerUnavailable -> MessageDialog(stringResource(R.string.free_space_unavailable), onDismiss)
        is FreeSpaceStep.Finished ->
            MessageDialog(
                finishedMessage(step, Formatter.formatShortFileSize(context, step.freed.bytes)),
                onDismiss,
            )
        FreeSpaceStep.Idle, is FreeSpaceStep.Checking, FreeSpaceStep.Removing -> Unit
    }
}

@Composable
private fun finishedMessage(
    step: FreeSpaceStep.Finished,
    size: String,
): String {
    val freed = step.freed
    val main =
        when {
            freed.removed == 0 -> stringResource(R.string.free_space_nothing_removed)
            step.mode == RemovalMode.TRASH -> pluralStringResource(R.plurals.free_space_trashed, freed.removed, freed.removed, size)
            else -> pluralStringResource(R.plurals.free_space_freed, freed.removed, size, freed.removed)
        }
    return if (freed.kept > 0 && freed.removed > 0) {
        main + " " + pluralStringResource(R.plurals.free_space_kept, freed.kept, freed.kept)
    } else {
        main
    }
}

@Composable
private fun MessageDialog(
    message: String,
    onDismiss: () -> Unit,
) {
    val colors = FotobunkerTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        textContentColor = colors.text,
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.free_space_ok)) }
        },
    )
}
