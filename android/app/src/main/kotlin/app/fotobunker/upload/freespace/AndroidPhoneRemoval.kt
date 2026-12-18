package app.fotobunker.upload.freespace

import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi

class AndroidPhoneRemoval(
    context: Context,
) : PhoneRemoval {
    private val resolver: ContentResolver = context.contentResolver

    override val canAskOnce: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    @RequiresApi(Build.VERSION_CODES.R)
    override fun batchPrompt(
        uris: List<String>,
        mode: RemovalMode,
    ): IntentSender {
        check(canAskOnce) { "A batch prompt needs Android 11" }
        val parsed = uris.map(Uri::parse)
        return when (mode) {
            RemovalMode.DELETE -> MediaStore.createDeleteRequest(resolver, parsed)
            RemovalMode.TRASH -> MediaStore.createTrashRequest(resolver, parsed, true)
        }.intentSender
    }

    override fun removeOne(uri: String): SingleRemoval =
        try {
            if (resolver.delete(Uri.parse(uri), null, null) > 0) SingleRemoval.Removed else SingleRemoval.Refused
        } catch (error: RecoverableSecurityException) {
            SingleRemoval.NeedsApproval(error.userAction.actionIntent.intentSender)
        } catch (error: SecurityException) {
            SingleRemoval.Refused
        }

    /** A trashed file is hidden from a normal query, so it counts as gone; an unreadable row counts as still there. */
    override fun isOnPhone(uri: String): Boolean =
        try {
            resolver.query(Uri.parse(uri), arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } ?: true
        } catch (error: SecurityException) {
            true
        } catch (error: IllegalArgumentException) {
            true
        }
}
