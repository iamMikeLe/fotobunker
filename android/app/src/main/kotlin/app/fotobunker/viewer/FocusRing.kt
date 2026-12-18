package app.fotobunker.viewer

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import app.fotobunker.theme.FotobunkerTheme

/** A visible outline while the control has keyboard focus. Put it before `clickable` so it sits outside it. */
fun Modifier.focusRing(): Modifier =
    composed {
        var focused by remember { mutableStateOf(false) }
        val color = FotobunkerTheme.colors.accentOnDark
        onFocusChanged { focused = it.hasFocus }.then(if (focused) Modifier.border(2.dp, color, RoundedCornerShape(12.dp)) else Modifier)
    }
