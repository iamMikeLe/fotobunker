package app.fotobunker.settings

import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.fotobunker.R
import app.fotobunker.navigation.PlaceholderScreen

/** Placeholder until settings are built. It carries the sign-out button so the session can be ended. */
@Composable
fun SettingsScreen(onSignOut: () -> Unit) {
    PlaceholderScreen(R.string.title_settings) {
        OutlinedButton(onClick = onSignOut) { Text(stringResource(R.string.settings_sign_out)) }
    }
}
