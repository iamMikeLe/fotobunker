package app.fotobunker.session

import kotlinx.coroutines.flow.Flow

interface SessionStore {
    /** Emits the current session, or null when signed out. */
    val session: Flow<Session?>

    suspend fun current(): Session?

    suspend fun save(session: Session)

    suspend fun clear()

    /**
     * Stores [new] (or signs out, for null) only if the stored session is still [expected]; false when it
     * is not. Checked and written as one step, so a sign-in that happened meanwhile is never overwritten.
     */
    suspend fun replaceIfCurrent(
        expected: Session,
        new: Session?,
    ): Boolean
}
