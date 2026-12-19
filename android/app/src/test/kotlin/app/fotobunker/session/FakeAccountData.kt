package app.fotobunker.session

/** Records what the session code asks the upload feature to do, and what the stored session was at that moment. */
class FakeAccountData(
    private val store: SessionStore,
) : AccountData {
    val events = mutableListOf<String>()
    var sessionDuringClear: Session? = null

    override fun stopWork() {
        events += "stop"
    }

    override suspend fun clearForNewAccount() {
        sessionDuringClear = store.current()
        events += "clear"
    }
}

class InMemoryLastAccountStore(
    var account: Account? = null,
) : LastAccountStore {
    override suspend fun get(): Account? = account

    override suspend fun set(account: Account) {
        this.account = account
    }
}
