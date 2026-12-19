package app.fotobunker.upload

import app.fotobunker.session.AccountData

/** What the upload feature forgets or stops when the person signs out or another account signs in. */
class UploadAccountData(
    private val queue: UploadDao,
    private val settings: UploadSettingsStore,
    private val guard: UploadItemGuard,
    private val cancelWork: () -> Unit,
    private val resumeWork: suspend () -> Unit,
    private val forgetPresets: suspend () -> Unit,
) : AccountData {
    override fun stopWork() = cancelWork()

    override suspend fun resumeWork() = resumeWork.invoke()

    override suspend fun clearForNewAccount() {
        cancelWork()
        guard.hold {
            queue.deleteAll()
            settings.resetBackup()
        }
        forgetPresets()
    }
}
