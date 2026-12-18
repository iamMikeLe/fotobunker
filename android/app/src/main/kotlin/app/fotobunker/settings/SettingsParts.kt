package app.fotobunker.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.optimise.BuiltInPresets
import app.fotobunker.theme.FotobunkerTheme

/** A titled card, the way `Settings.dc.html` groups its rows. */
@Composable
internal fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title.uppercase(),
            Modifier.padding(start = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(FotobunkerTheme.cardShape)
                .background(FotobunkerTheme.colors.surface)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            content = content,
        )
    }
}

/** A row that opens another screen. */
@Composable
internal fun SettingsLink(
    label: String,
    detail: String? = null,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** One choice out of several, shown as chips that wrap onto more lines at large font sizes. */
@Composable
internal fun <T> ChoiceChips(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FotobunkerTheme.colors
    FlowRow(
        modifier.fillMaxWidth().selectableGroup().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Text(
                label,
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(FotobunkerTheme.controlShape)
                    .background(if (isSelected) colors.chip else colors.surfaceMuted)
                    .selectable(isSelected, role = Role.RadioButton, onClick = { onSelect(value) })
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isSelected) colors.accent else colors.text,
            )
        }
    }
}

/** The title of a screen opened from Settings, with the way back. */
@Composable
fun BackHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(onClick = onBack, Modifier.size(48.dp)) {
            Icon(
                painterResource(R.drawable.ic_arrow_back),
                contentDescription = stringResource(R.string.back),
                tint = MaterialTheme.colorScheme.onBackground,
            )
        }
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

/** The preset's name in words; the three names are fixed by the server. */
@Composable
internal fun presetLabel(name: String): String =
    when (name) {
        "space_saver" -> stringResource(R.string.preset_space_saver)
        "high_quality" -> stringResource(R.string.preset_high_quality)
        "balanced" -> stringResource(R.string.preset_balanced)
        else -> name.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

/** The chips for choosing a preset: [names] when the server's list is known, else the three built-in ones. */
@Composable
internal fun presetOptions(names: List<String> = BuiltInPresets.all.map { it.name }): List<Pair<String, String>> =
    names.map { it to presetLabel(it) }
