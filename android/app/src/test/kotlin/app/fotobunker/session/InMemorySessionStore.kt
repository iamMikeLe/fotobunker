package app.fotobunker.session

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class InMemorySessionStore(
    initial: Session? = null,
) : SessionStore {
    private val state = MutableStateFlow(initial)

    override val session: Flow<Session?> = state

    override suspend fun current(): Session? = state.value

    override suspend fun save(session: Session) {
        state.value = session
    }

    override suspend fun clear() {
        state.value = null
    }

    override suspend fun replaceIfCurrent(
        expected: Session,
        new: Session?,
    ): Boolean {
        if (state.value != expected) return false
        state.value = new
        return true
    }
}
