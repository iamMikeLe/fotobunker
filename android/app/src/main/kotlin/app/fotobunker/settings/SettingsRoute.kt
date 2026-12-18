package app.fotobunker.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fotobunker.upload.MediaAccessLevel
import app.fotobunker.upload.MediaPermissions
import app.fotobunker.upload.currentAccess
import app.fotobunker.upload.rememberNotificationPermissionRequest

/** Connects the settings screen to its view model and to the photo access prompt that backup needs. */
@Composable
fun SettingsRoute(
    onOpenTrash: () -> Unit,
    onOpenAdmin: () -> Unit,
    onSignOut: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var access by remember { mutableStateOf(currentAccess(context)) }
    var backupDenied by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = currentAccess(context) }

    val askForNotifications = rememberNotificationPermissionRequest()
    val mediaPermissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            access = currentAccess(context)
            backupDenied = access == MediaAccessLevel.NONE
            // Turned on only when some access was given; a "no" leaves it off and the message on screen explains.
            if (access != MediaAccessLevel.NONE) {
                askForNotifications()
                viewModel.setAutoBackup(true)
            }
        }

    SettingsScreen(
        state = state,
        backupAccess = access,
        backupDenied = backupDenied,
        onChoosePreset = viewModel::choosePreset,
        onWifiOnlyChange = viewModel::setWifiOnly,
        onChargingOnlyForVideosChange = viewModel::setChargingOnlyForVideos,
        onAutoBackupChange = { enabled ->
            backupDenied = false
            when {
                !enabled -> viewModel.setAutoBackup(false)
                access == MediaAccessLevel.NONE -> mediaPermissions.launch(MediaPermissions.required(Build.VERSION.SDK_INT))
                else -> viewModel.setAutoBackup(true)
            }
        },
        onOpenAppSettings = {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        },
        onThemeChange = viewModel::setTheme,
        onOpenTrash = onOpenTrash,
        onOpenAdmin = onOpenAdmin,
        onSignOut = onSignOut,
    )
}
