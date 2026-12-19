package app.fotobunker.session

/** What the app keeps for an account besides the session. The upload feature implements it. */
interface AccountData {
    /** Cancels the running and scheduled upload and camera-backup work. Anything queued stays. */
    fun stopWork()

    /** Forgets the previous account's queue and turns camera backup off. Runs before a new session is saved. */
    suspend fun clearForNewAccount()
}

/** The account that was last signed in on this phone. It survives sign-out. */
interface LastAccountStore {
    suspend fun get(): Account?

    suspend fun set(account: Account)
}
