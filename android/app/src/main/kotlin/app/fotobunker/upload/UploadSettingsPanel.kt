package app.fotobunker.upload

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme

/** One phrase of the panel's one-line summary. */
enum class SummaryPart {
    WIFI_ONLY,
    ANY_NETWORK,
    VIDEOS_WHILE_CHARGING,
    BACKUP_ON,
    BACKUP_OFF,
}

/** The rules in the order they are shown; [backupActive] is false when backup is on but the photo access is gone. */
fun summaryParts(
    settings: UploadSettings,
    backupActive: Boolean,
): List<SummaryPart> =
    listOfNotNull(
        if (settings.wifiOnly) SummaryPart.WIFI_ONLY else SummaryPart.ANY_NETWORK,
        SummaryPart.VIDEOS_WHILE_CHARGING.takeIf { settings.chargingOnlyForVideos },
        if (settings.autoBackup && backupActive) SummaryPart.BACKUP_ON else SummaryPart.BACKUP_OFF,
    )

private fun SummaryPart.label(): Int =
    when (this) {
        SummaryPart.WIFI_ONLY -> R.string.upload_summary_wifi_only
        SummaryPart.ANY_NETWORK -> R.string.upload_summary_any_network
        SummaryPart.VIDEOS_WHILE_CHARGING -> R.string.upload_summary_videos_charging
        SummaryPart.BACKUP_ON -> R.string.upload_summary_backup_on
        SummaryPart.BACKUP_OFF -> R.string.upload_summary_backup_off
    }

/** The upload switches in a panel above the bottom menu: a summary row that opens to the switches. */
@Composable
fun UploadSettingsPanel(
    settings: UploadSettings,
    backupAccess: MediaAccessLevel,
    backupDenied: Boolean,
    onOpenChange: (Boolean) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onChargingOnlyForVideosChange: (Boolean) -> Unit,
    onAutoBackupChange: (Boolean) -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FotobunkerTheme.colors
    val open = settings.switchesPanelOpen
    val backupActive = backupAccess != MediaAccessLevel.NONE
    val separator = stringResource(R.string.upload_summary_separator)
    val summary = summaryParts(settings, backupActive).map { stringResource(it.label()) }.joinToString(separator)
    val stateText = stringResource(if (open) R.string.upload_panel_open else R.string.upload_panel_closed)
    Column(modifier.fillMaxWidth().background(colors.surface)) {
        HorizontalDivider(color = colors.divider)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = { onOpenChange(!open) })
                .semantics { stateDescription = stateText }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.upload_panel_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            // Decorative: the row already says whether it is open.
            Icon(
                painterResource(R.drawable.ic_expand),
                contentDescription = null,
                modifier = Modifier.size(24.dp).rotate(if (open) 180f else 0f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(open) {
            // About 40% of the screen at most; at large text sizes the body scrolls inside the panel.
            val maxBodyHeight = LocalWindowInfo.current.containerDpSize.height * 0.4f
            Column(
                Modifier
                    .heightIn(max = maxBodyHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                SettingSwitch(R.string.upload_setting_wifi, settings.wifiOnly, onWifiOnlyChange)
                SettingSwitch(R.string.upload_setting_charging, settings.chargingOnlyForVideos, onChargingOnlyForVideosChange)
                SettingSwitch(R.string.upload_setting_backup, settings.autoBackup && backupActive, onAutoBackupChange)
                BackupAccessNotice(settings.autoBackup, backupAccess, backupDenied, onOpenAppSettings)
            }
        }
    }
}
