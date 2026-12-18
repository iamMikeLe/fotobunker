package app.fotobunker.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme

/** The details of one item, as in the design: label on the left, value on the right. */
@Composable
fun InfoPanel(
    info: ViewerInfo,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(FotobunkerTheme.colors.surface, FotobunkerTheme.cardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        InfoRow(R.string.viewer_info_taken, "${info.date}, ${info.time}")
        InfoRow(
            R.string.viewer_info_time_zone,
            if (info.zoneRecorded) info.zone else stringResource(R.string.viewer_info_time_zone_phone, info.zone),
        )
        InfoRow(R.string.viewer_info_resolution, info.resolution)
        info.duration?.let { InfoRow(R.string.viewer_info_duration, it) }
        InfoRow(R.string.viewer_info_stored, info.size)
        InfoRow(R.string.viewer_info_original, info.originalSize)
        InfoRow(
            R.string.viewer_info_saved,
            info.savedPercent?.let { stringResource(R.string.viewer_info_saved_percent, it) }
                ?: stringResource(R.string.viewer_info_not_smaller),
        )
        InfoRow(R.string.viewer_info_preset, info.preset ?: stringResource(R.string.viewer_info_preset_none))
        InfoRow(R.string.viewer_info_hdr, stringResource(if (info.hdr) R.string.viewer_info_yes else R.string.viewer_info_no))
    }
}

@Composable
private fun InfoRow(
    label: Int,
    value: String,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, color = FotobunkerTheme.colors.textMuted)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = FotobunkerTheme.colors.text,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}
