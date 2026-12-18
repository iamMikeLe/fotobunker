package app.fotobunker.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.library.StorageCard
import app.fotobunker.theme.ThemeChoice
import app.fotobunker.upload.BackupAccessNotice
import app.fotobunker.upload.MediaAccessLevel
import app.fotobunker.upload.SettingSwitch

/** Everything on the settings screen. State comes in, events go out. */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    backupAccess: MediaAccessLevel,
    backupDenied: Boolean,
    onChoosePreset: (String) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onChargingOnlyForVideosChange: (Boolean) -> Unit,
    onAutoBackupChange: (Boolean) -> Unit,
    onOpenAppSettings: () -> Unit,
    onThemeChange: (ThemeChoice) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenAdmin: () -> Unit,
    onSignOut: () -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding =
            androidx.compose.foundation.layout
                .PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Text(
                stringResource(R.string.title_settings),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        item { PresetSection(state, onChoosePreset) }
        item {
            SettingsSection(stringResource(R.string.settings_backup)) {
                SettingSwitch(R.string.upload_setting_wifi, state.upload.wifiOnly, onWifiOnlyChange)
                SettingSwitch(R.string.upload_setting_charging, state.upload.chargingOnlyForVideos, onChargingOnlyForVideosChange)
                SettingSwitch(
                    R.string.upload_setting_backup,
                    state.upload.autoBackup && backupAccess != MediaAccessLevel.NONE,
                    onAutoBackupChange,
                )
                BackupAccessNotice(state.upload.autoBackup, backupAccess, backupDenied, onOpenAppSettings)
            }
        }
        item {
            SettingsSection(stringResource(R.string.settings_theme)) {
                ChoiceChips(
                    options =
                        listOf(
                            ThemeChoice.SYSTEM to stringResource(R.string.settings_theme_system),
                            ThemeChoice.LIGHT to stringResource(R.string.settings_theme_light),
                            ThemeChoice.DARK to stringResource(R.string.settings_theme_dark),
                            ThemeChoice.SAND to stringResource(R.string.settings_theme_sand),
                        ),
                    selected = state.theme,
                    onSelect = onThemeChange,
                )
            }
        }
        item {
            SettingsSection(stringResource(R.string.settings_storage)) {
                state.storage?.let { StorageCard(it, Modifier.padding(vertical = 4.dp)) }
                    ?: Text(
                        stringResource(R.string.settings_storage_unavailable),
                        Modifier.padding(vertical = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                SettingsLink(stringResource(R.string.title_trash), stringResource(R.string.settings_trash_detail), onOpenTrash)
            }
        }
        if (state.isAdmin) {
            item {
                SettingsSection(stringResource(R.string.settings_admin)) {
                    SettingsLink(stringResource(R.string.settings_admin_users), stringResource(R.string.settings_admin_detail), onOpenAdmin)
                }
            }
        }
        item {
            OutlinedButton(onClick = onSignOut, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.settings_sign_out))
            }
        }
    }
}

@Composable
private fun PresetSection(
    state: SettingsUiState,
    onChoose: (String) -> Unit,
) {
    SettingsSection(stringResource(R.string.settings_optimisation)) {
        val presets = state.presets
        if (presets == null) {
            // Without the server's list the three built-in names still work: the phone keeps the choice.
            ChoiceChips(
                options = listOf("space_saver", "balanced", "high_quality").map { it to presetLabel(it) },
                selected = state.selectedPreset,
                onSelect = onChoose,
            )
            Text(
                stringResource(R.string.settings_presets_offline),
                Modifier.padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            ChoiceChips(presets.presets.map { it.name to it.label }, state.selectedPreset, onChoose)
            Text(
                stringResource(
                    R.string.settings_server_default,
                    presets.presets.firstOrNull { it.name == presets.serverDefault }?.label ?: presetLabel(presets.serverDefault),
                ),
                Modifier.padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A readable name for a preset when the server's own label is not at hand. */
private fun presetLabel(name: String) = name.replace('_', ' ').replaceFirstChar { it.uppercase() }
