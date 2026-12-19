package app.fotobunker.upload

import app.fotobunker.session.Account
import app.fotobunker.session.SessionStore
import app.fotobunker.session.account

/**
 * Processes one item for the account a worker started with. The check and the item happen while holding the
 * [UploadItemGuard], so a switch to another account cannot fall in between.
 */
class UploadItemRun(
    private val sessions: SessionStore,
    private val guard: UploadItemGuard,
    private val process: suspend (item: UploadItem, countAttempt: Boolean) -> ProcessOutcome,
) {
    /** The outcome, or null when the account is no longer the signed-in one and the item was left alone. */
    suspend fun run(
        account: Account,
        item: UploadItem,
        countAttempt: Boolean = true,
    ): ProcessOutcome? = guard.hold { if (sessions.current()?.account == account) process(item, countAttempt) else null }
}
