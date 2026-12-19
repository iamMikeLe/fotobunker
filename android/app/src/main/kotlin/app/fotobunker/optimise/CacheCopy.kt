package app.fotobunker.optimise

import app.fotobunker.upload.ByteSource
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.OutputStream

private const val COPY_BUFFER_BYTES = 64 * 1024

/**
 * Copies [source] into [target], a file in the cache. Returns false, with nothing left behind, when [target] cannot
 * be written (a full phone, say): the caller then uploads the original unchanged. A failing read of [source] throws
 * its [IOException], so an original that cannot be read still fails the item instead of being sent half-read.
 * Cancelling stops the copy.
 */
internal suspend fun copyToCache(
    source: ByteSource,
    target: File,
    openTarget: (File) -> OutputStream = { it.outputStream() },
): Boolean {
    var complete = false
    try {
        source.open(0).use { input ->
            val output =
                try {
                    openTarget(target)
                } catch (error: IOException) {
                    return false
                }
            var written = false
            try {
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    try {
                        output.write(buffer, 0, count)
                    } catch (error: IOException) {
                        return false
                    }
                }
                written = true
            } finally {
                // A close that fails is a write that failed: the end of the file may not have reached the disk.
                val closed =
                    try {
                        output.close()
                        true
                    } catch (error: IOException) {
                        false
                    }
                if (!closed && written) return false
            }
        }
        complete = true
        return true
    } finally {
        if (!complete) target.delete()
    }
}
