package app.fotobunker.optimise

import java.io.File

/**
 * The folder in the cache where the optimisers write the files they make. A file stays here while its upload is
 * unfinished, so a retry can use it; the system may clear the cache at any time, so a file may also be gone.
 * Only the name of a file is kept in the queue, never a path.
 */
class OptimisedFiles(
    val directory: File,
) {
    /** The file called [name]; only the last part of [name] is used, so it can never point outside the folder. */
    fun resolve(name: String): File = File(directory, File(name).name)

    fun delete(name: String?) {
        if (name != null) resolve(name).delete()
    }

    /** Deletes every file whose name is not in [keep], including half-written ones left by a process that died. */
    fun deleteExcept(keep: Set<String>) {
        directory
            .listFiles()
            .orEmpty()
            .filter { it.name !in keep }
            .forEach { it.delete() }
    }

    companion object {
        const val FOLDER_NAME = "optimise"
    }
}
