package app.fotobunker.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme

@Composable
internal fun TopBar(
    info: ViewerInfo?,
    onClose: () -> Unit,
) {
    val colors = FotobunkerTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(48.dp).focusRing().clickable(onClickLabel = null, role = Role.Button, onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.viewer_back), tint = colors.text)
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            if (info != null) {
                Text(
                    info.date,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    "${info.time} · ${info.offset}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Box(Modifier.size(48.dp)) // keeps the title centred
    }
}

@Composable
internal fun ActionBar(
    showInfo: Boolean,
    canDelete: Boolean,
    onToggleInfo: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = FotobunkerTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        ActionButton(
            R.drawable.ic_info,
            if (showInfo) R.string.viewer_info_hide else R.string.viewer_info,
            colors.text,
            true,
            onToggleInfo,
            Modifier.weight(1f),
        )
        ActionButton(
            R.drawable.ic_delete,
            R.string.viewer_delete,
            MaterialTheme.colorScheme.error,
            canDelete,
            onDelete,
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun ActionButton(
    icon: Int,
    label: Int,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .heightIn(min = 64.dp)
            .focusRing()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = if (enabled) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(22.dp),
        )
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) tint else tint.copy(alpha = 0.4f),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ConfirmDelete(
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.viewer_delete_title)) },
        text = { Text(stringResource(R.string.viewer_delete_body)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
            ) { Text(stringResource(R.string.viewer_delete_confirm), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.viewer_delete_cancel)) } },
    )
}

/** A page of the list did not load. Announced politely; one line with the retry beside it, so it stays small in landscape. */
@Composable
internal fun LoadErrorBar(onRetry: () -> Unit) {
    val colors = FotobunkerTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.scrim)
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.library_error_title),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onTile,
        )
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.library_retry), color = colors.accentOnDark)
        }
    }
}
