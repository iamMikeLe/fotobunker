package app.fotobunker.session

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

/** One person on one server. What belongs to an account (the upload queue, camera backup) is kept per account. */
data class Account(
    val serverUrl: String,
    val userId: UUID,
) {
    /** True when both are the same person and their servers share scheme, host and port. */
    fun sharesOriginAndUserWith(other: Account): Boolean {
        val mine = serverUrl.toHttpUrlOrNull()
        val theirs = other.serverUrl.toHttpUrlOrNull()
        if (mine == null || theirs == null) return false
        return userId == other.userId && mine.scheme == theirs.scheme && mine.host == theirs.host && mine.port == theirs.port
    }
}

val Session.account: Account
    get() = Account(serverUrl.toHttpUrlOrNull()?.toString()?.trimEnd('/') ?: serverUrl.trimEnd('/'), userId)
