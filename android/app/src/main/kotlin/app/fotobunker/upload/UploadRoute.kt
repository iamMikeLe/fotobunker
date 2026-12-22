package app.fotobunker.upload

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
import androidx.core.app.ActivityCompat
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
    var originalsReadable by remember { mutableStateOf(canReadOriginals(context)) }
    var backupDenied by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        access = currentAccess(context)
        originalsReadable = canReadOriginals(context)
    }

    val askForNotifications = rememberNotificationPermissionRequest()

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

    // Asked from the notice about picked photos: nothing is switched on, and when the system will not ask again
    // (it was refused for good) the app settings open instead.
    val originalsPermissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            access = currentAccess(context)
            originalsReadable = canReadOriginals(context)
            // Another tap asks again; only a refusal for good (the system will not show the prompt) goes to settings.
            if (!originalsReadable && refusedForGood(context)) context.startActivity(appSettingsIntent(context))
        }

    UploadScreen(
        state = state,
        pickedKeepsLocation = originalsReadable,
        onGrantOriginalsAccess = { originalsPermissions.launch(MediaPermissions.required(Build.VERSION.SDK_INT)) },
        backupAccess = access,
        backupDenied = backupDenied,
        onPick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        onRetry = viewModel::retry,
        onRetryFailed = viewModel::retryAllFailed,
        onClearFinished = viewModel::clearFinished,
        onWifiOnlyChange = viewModel::setWifiOnly,
        onChargingOnlyForVideosChange = viewModel::setChargingOnlyForVideos,
        onSwitchesPanelOpenChange = viewModel::setSwitchesPanelOpen,
        onAutoBackupChange = { enabled ->
            backupDenied = false
            when {
                !enabled -> viewModel.setAutoBackup(false)
                access == MediaAccessLevel.NONE -> mediaPermissions.launch(MediaPermissions.required(Build.VERSION.SDK_INT))
                else -> viewModel.setAutoBackup(true)
            }
        },
        freeSpace = { FreeSpaceSection() },
        onOpenAppSettings = { context.startActivity(appSettingsIntent(context)) },
    )
}

internal fun currentAccess(context: android.content.Context): MediaAccessLevel =
    MediaPermissions.levelFor(Build.VERSION.SDK_INT, grantedMediaPermissions(context))

private fun canReadOriginals(context: android.content.Context): Boolean =
    MediaPermissions.canReadOriginals(Build.VERSION.SDK_INT, grantedMediaPermissions(context))

private fun appSettingsIntent(context: android.content.Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

// After a denial the system still offers the prompt while it says a rationale should be shown; once it does not, the
// prompt is never shown again.
private fun refusedForGood(context: android.content.Context): Boolean {
    var current = context
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) {
            return MediaPermissions
                .required(Build.VERSION.SDK_INT)
                .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                .none { ActivityCompat.shouldShowRequestPermissionRationale(current, it) }
        }
        current = current.baseContext
    }
    return true
}
