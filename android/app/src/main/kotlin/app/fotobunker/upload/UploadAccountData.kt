package app.fotobunker.upload

import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.session.AccountData

/** What the upload feature forgets or stops when the person signs out or another account signs in. */
class UploadAccountData(
    private val queue: UploadDao,
    private val settings: UploadSettingsStore,
    private val guard: UploadItemGuard,
    private val queueLock: UploadQueueLock,
    private val files: OptimisedFiles,
    private val cancelWork: suspend () -> Unit,
    private val resumeWork: suspend () -> Unit,
    private val forgetPresets: suspend () -> Unit,
) : AccountData {
    override suspend fun stopWork() = cancelWork()

    override suspend fun resumeWork() = resumeWork.invoke()

    override suspend fun clearForNewAccount() {
        cancelWork()
        // The item guard first, then the queue lock: the order every holder of both uses. The guard is also what
        // keeps the optimisers from writing while the old account's files are removed with its queue.
        guard.hold {
            queueLock.hold {
                queue.deleteAll()
                settings.resetBackup()
            }
            files.deleteExcept(emptySet())
        }
        forgetPresets()
    }
}
