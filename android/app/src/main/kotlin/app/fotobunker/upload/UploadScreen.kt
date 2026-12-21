package app.fotobunker.upload

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme

/** The upload queue, the rules that govern it, and the way to add files. State comes in, events go out. */
@Composable
fun UploadScreen(
    state: UploadUiState,
    backupAccess: MediaAccessLevel,
    /** Picked files can be traced to their originals, so they keep their location; false shows a notice. */
    pickedKeepsLocation: Boolean,
    onGrantOriginalsAccess: () -> Unit,
    /** The person just said no to photo access: say why the switch stayed off. */
    backupDenied: Boolean,
    onPick: () -> Unit,
    onRetry: (UploadItem) -> Unit,
    onRetryFailed: () -> Unit,
    onClearFinished: () -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onChargingOnlyForVideosChange: (Boolean) -> Unit,
    onSwitchesPanelOpenChange: (Boolean) -> Unit,
    onAutoBackupChange: (Boolean) -> Unit,
    onOpenAppSettings: () -> Unit,
    /** The "Free up space" card; empty until some uploaded files can be removed from the phone. */
    freeSpace: @Composable () -> Unit = {},
) {
    val colors = FotobunkerTheme.colors
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // One scrolling list, so nothing is cut off at a narrow width or a large font size; the panel stays below it.
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                FlowRow(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.title_upload),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Button(
                        onClick = onPick,
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    ) { Text(stringResource(R.string.upload_pick)) }
                }
            }
            if (!pickedKeepsLocation) item { PickedLocationNotice(onGrantOriginalsAccess) }
            item { Column(Modifier.padding(horizontal = 16.dp)) { freeSpace() } }
            item { QueueHeader(state) }
            if (state.items.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.upload_queue_empty),
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.items, key = { it.id }) { item ->
                UploadItemRow(item, onRetry = { onRetry(item) }, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
            }
            if (state.items.any { it.status == UploadStatus.FAILED } || state.finishedCount > 0) {
                item {
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.items.any { it.status == UploadStatus.FAILED }) {
                            TextButton(onClick = onRetryFailed, Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.upload_retry_failed))
                            }
                        }
                        if (state.finishedCount > 0) {
                            TextButton(onClick = onClearFinished, Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.upload_clear_finished))
                            }
                        }
                    }
                }
            }
        }
        UploadSettingsPanel(
            settings = state.settings,
            backupAccess = backupAccess,
            backupDenied = backupDenied,
            onOpenChange = onSwitchesPanelOpenChange,
            onWifiOnlyChange = onWifiOnlyChange,
            onChargingOnlyForVideosChange = onChargingOnlyForVideosChange,
            onAutoBackupChange = onAutoBackupChange,
            onOpenAppSettings = onOpenAppSettings,
        )
    }
}

@Composable
private fun QueueHeader(state: UploadUiState) {
    val context = LocalContext.current
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            stringResource(R.string.upload_queue_title, state.finishedCount, state.totalCount),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        state.savedSizes?.let { (before, after) ->
            Text(
                stringResource(
                    R.string.upload_sizes_before_after,
                    Formatter.formatShortFileSize(context, before),
                    Formatter.formatShortFileSize(context, after),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun SettingSwitch(
    label: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = FotobunkerTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(label),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = colors.knob,
                    checkedTrackColor = colors.accent,
                    checkedBorderColor = colors.accent,
                    uncheckedThumbColor = colors.knob,
                    uncheckedTrackColor = colors.switchOff,
                    uncheckedBorderColor = colors.switchOff,
                ),
        )
    }
}

@Composable
internal fun BackupAccessNotice(
    autoBackup: Boolean,
    access: MediaAccessLevel,
    denied: Boolean,
    onOpenAppSettings: () -> Unit,
) {
    val message =
        when {
            denied || autoBackup && access == MediaAccessLevel.NONE -> R.string.upload_backup_denied
            autoBackup && access == MediaAccessLevel.PARTIAL -> R.string.upload_backup_partial
            else -> return
        }
    Text(stringResource(message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton(onClick = onOpenAppSettings, Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.upload_backup_open_settings))
    }
}

@Composable
private fun PickedLocationNotice(onGrant: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(
            stringResource(R.string.upload_picked_without_location),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(onClick = onGrant, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.upload_picked_allow_access)) }
    }
}
