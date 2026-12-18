package app.fotobunker.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme

private val MARKER_SIZE = 22.dp

/** Drawn over a tile while selecting: an accent frame and a check when picked, an empty ring when not. */
@Composable
fun BoxScope.SelectionMarker(selected: Boolean) {
    val colors = FotobunkerTheme.colors
    if (selected) Box(Modifier.matchParentSize().border(3.dp, colors.accent, FotobunkerTheme.thumbShape))
    val markerModifier =
        Modifier
            .align(Alignment.TopStart)
            .padding(6.dp)
            .size(MARKER_SIZE)
            .clip(CircleShape)
            .clearAndSetSemantics {}
    if (selected) {
        Box(markerModifier.background(colors.accent), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(16.dp))
        }
    } else {
        Box(markerModifier.background(colors.scrim).border(2.dp, colors.onTile, CircleShape))
    }
}
