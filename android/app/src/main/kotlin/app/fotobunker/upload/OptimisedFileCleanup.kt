package app.fotobunker.upload

import app.fotobunker.optimise.OptimisedFiles

/**
 * Removes the files in the optimise folder that no waiting item uses: leftovers of a process that died while
 * it wrote one, and files of items that are finished or failed. Runs while holding the [UploadItemGuard], the
 * only place the optimisers write, so a file that is being made is never taken away.
 */
class OptimisedFileCleanup(
    private val queue: UploadDao,
    private val files: OptimisedFiles,
    private val guard: UploadItemGuard,
) {
    suspend fun removeUnused() = guard.hold { files.deleteExcept(queue.optimisedFilesInUse().toSet()) }
}
