package app.fotobunker.session

import kotlinx.coroutines.flow.Flow

interface SessionStore {
    /** Emits the current session, or null when signed out. */
    val session: Flow<Session?>

    suspend fun current(): Session?

    suspend fun save(session: Session)

    suspend fun clear()
}
