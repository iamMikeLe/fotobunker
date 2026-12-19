package app.fotobunker.session

/** What the app keeps for an account besides the session. The upload feature implements it. */
interface AccountData {
    /** Cancels the running and scheduled upload and camera-backup work. Anything queued stays. */
    suspend fun stopWork()

    /** Starts the work again for the signed-in account: queued uploads and, when it is on, camera backup. */
    suspend fun resumeWork()

    /** Forgets the previous account's queue, turns camera backup off and drops its preset choice. Runs before a new session is saved. */
    suspend fun clearForNewAccount()
}

/** The account that was last signed in on this phone. It survives sign-out. */
interface LastAccountStore {
    suspend fun get(): Account?

    suspend fun set(account: Account)

    suspend fun clear()
}
