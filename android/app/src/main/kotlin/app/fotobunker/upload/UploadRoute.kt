package app.fotobunker.upload

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fotobunker.upload.freespace.FreeSpaceSection

/** Connects the Upload screen to the photo picker, the permission prompts and the view model. */
@Composable
fun UploadRoute(viewModel: UploadViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var access by remember { mutableStateOf(currentAccess(context)) }
    var backupDenied by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = currentAccess(context) }

    // Asked once, when the first upload starts. Saying no is fine: the upload still runs, with no notification.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
            if (uris.isNotEmpty()) {
                askForNotifications()
                viewModel.onPicked(uris.map(Uri::toString))
            }
        }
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

    UploadScreen(
        state = state,
        backupAccess = access,
        backupDenied = backupDenied,
        onPick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        onRetry = viewModel::retry,
        onRetryFailed = viewModel::retryAllFailed,
        onClearFinished = viewModel::clearFinished,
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
        freeSpace = { FreeSpaceSection() },
        onOpenAppSettings = {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        },
    )
}

private fun currentAccess(context: android.content.Context): MediaAccessLevel {
    val granted =
        MediaPermissions
            .required(Build.VERSION.SDK_INT)
            .filter { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
            .toSet()
    return MediaPermissions.levelFor(Build.VERSION.SDK_INT, granted)
}
