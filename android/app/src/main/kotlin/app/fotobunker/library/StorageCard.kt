package app.fotobunker.library

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme

/** What optimising saved, what is stored, and how much of the quota is used when there is one. */
@Composable
fun StorageCard(
    storage: StorageSummary,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = FotobunkerTheme.colors

    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    val before = storage.usedBytes + storage.savedBytes
    val quota = storage.quotaBytes?.takeIf { it > 0 }
    // With a quota the bar is how full it is; without one it is the share of the original size that was saved.
    val fraction =
        if (quota != null) {
            storage.usedBytes.toFloat() / quota
        } else if (before > 0) {
            storage.savedBytes.toFloat() / before
        } else {
            0f
        }
    Column(
        modifier
            .fillMaxWidth()
            .clip(FotobunkerTheme.cardShape)
            .background(colors.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(R.string.library_storage_saved, size(storage.savedBytes)),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                if (quota != null) {
                    stringResource(R.string.library_storage_used_of_quota, size(storage.usedBytes), size(quota))
                } else {
                    stringResource(R.string.library_storage_used, size(storage.usedBytes))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(FotobunkerTheme.trackShape)
                .background(colors.track),
        ) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(colors.accent))
        }
        if (storage.savedBytes > 0) {
            Text(
                stringResource(R.string.library_storage_before_after, size(storage.usedBytes), size(before)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
