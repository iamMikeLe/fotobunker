package app.fotobunker.upload.freespace

import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.result.IntentSenderRequest
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

class AndroidPhoneRemoval(
    private val context: Context,
) : PhoneRemoval {
    private val resolver: ContentResolver = context.contentResolver

    override val canAskOnce: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    @RequiresApi(Build.VERSION_CODES.R)
    override fun batchPrompt(
        uris: List<String>,
        mode: RemovalMode,
    ): SystemPrompt {
        check(canAskOnce) { "A batch prompt needs Android 11" }
        val parsed = uris.map(Uri::parse)
        return when (mode) {
            RemovalMode.DELETE -> MediaStore.createDeleteRequest(resolver, parsed)
            RemovalMode.TRASH -> MediaStore.createTrashRequest(resolver, parsed, true)
        }.intentSender.asPrompt()
    }

    override fun removeOne(uri: String): SingleRemoval =
        try {
            if (resolver.delete(Uri.parse(uri), null, null) > 0) SingleRemoval.Removed else SingleRemoval.Refused
        } catch (error: RecoverableSecurityException) {
            SingleRemoval.NeedsApproval(
                error.userAction.actionIntent.intentSender
                    .asPrompt(),
            )
        } catch (error: SecurityException) {
            SingleRemoval.Refused
        }

    /** Trashed files are asked for on purpose, so a trashed file is told apart from one that is gone. */
    override fun stateOf(uri: String): PhoneFileState {
        val trashedColumn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val arguments = Bundle()
        if (trashedColumn) arguments.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        val projection =
            if (trashedColumn) {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.IS_TRASHED,
                )
            } else {
                arrayOf(MediaStore.MediaColumns._ID)
            }
        return try {
            resolver.query(Uri.parse(uri), projection, arguments, null)?.use { cursor ->
                when {
                    // An empty answer means gone only when the app may see every file of this kind.
                    !cursor.moveToFirst() -> if (canSeeAll(uri)) PhoneFileState.GONE else PhoneFileState.UNKNOWN
                    trashedColumn && cursor.getInt(1) == 1 -> PhoneFileState.TRASHED
                    else -> PhoneFileState.PRESENT
                }
            } ?: PhoneFileState.PRESENT
        } catch (error: SecurityException) {
            // An unreadable row counts as still there.
            PhoneFileState.PRESENT
        } catch (error: IllegalArgumentException) {
            PhoneFileState.PRESENT
        }
    }

    override fun stamp(uri: String): FileStamp? {
        val generation = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val projection =
            if (generation) {
                arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.GENERATION_MODIFIED)
            } else {
                arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED)
            }
        return try {
            resolver.query(Uri.parse(uri), projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    FileStamp(cursor.getLong(0), cursor.getLong(1), if (generation) cursor.getLong(2) else 0L)
                }
            }
        } catch (error: SecurityException) {
            null
        } catch (error: IllegalArgumentException) {
            null
        }
    }

    private fun canSeeAll(uri: String): Boolean =
        hasFullReadAccess(Build.VERSION.SDK_INT, uri) {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    private fun IntentSender.asPrompt() = SystemPrompt { IntentSenderRequest.Builder(this).build() }
}
