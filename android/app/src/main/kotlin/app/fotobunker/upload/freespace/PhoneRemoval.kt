package app.fotobunker.upload.freespace

import androidx.activity.result.IntentSenderRequest

/** A system prompt the screen starts; the app never deletes without one. */
fun interface SystemPrompt {
    fun toRequest(): IntentSenderRequest
}

/** Delete forever, or move to the system trash (Android 11 and later), where it stays for about 30 days. */
enum class RemovalMode { DELETE, TRASH }

/** The answer to deleting one file on Android 10. */
sealed interface SingleRemoval {
    data object Removed : SingleRemoval

    /** The system asks the person first; start [prompt], then try the same file again. */
    data class NeedsApproval(
        val prompt: SystemPrompt,
    ) : SingleRemoval

    data object Refused : SingleRemoval
}

/** Removes files from the media library. The system always asks the person; the app never deletes silently. */
interface PhoneRemoval :
    PhonePresence,
    FileStamper {
    /** Android 11 and later can ask once for a whole batch; Android 10 asks file by file. */
    val canAskOnce: Boolean

    /** The one system prompt for all [uris] (needs [canAskOnce]). */
    fun batchPrompt(
        uris: List<String>,
        mode: RemovalMode,
    ): SystemPrompt

    /** Android 10: deletes one file, or says that the person must approve it first. */
    fun removeOne(uri: String): SingleRemoval
}
