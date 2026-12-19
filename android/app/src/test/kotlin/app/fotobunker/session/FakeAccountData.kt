package app.fotobunker.session

/** Records what the session code asks the upload feature to do, and what the stored session was at that moment. */
class FakeAccountData(
    private val store: SessionStore,
    private val lastAccount: LastAccountStore? = null,
) : AccountData {
    val events = mutableListOf<String>()
    var sessionDuringClear: Session? = null
    var sessionDuringResume: Session? = null
    var lastAccountDuringClear: Account? = null

    /** How many of the next resumes fail, as a store or scheduler error would. */
    var resumeFailures = 0

    override suspend fun stopWork() {
        events += "stop"
    }

    override suspend fun resumeWork() {
        if (resumeFailures > 0) {
            resumeFailures--
            throw IllegalStateException("scheduler unavailable")
        }
        sessionDuringResume = store.current()
        events += "resume"
    }

    override suspend fun clearForNewAccount() {
        sessionDuringClear = store.current()
        lastAccountDuringClear = lastAccount?.get()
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

    override suspend fun clear() {
        account = null
    }
}
