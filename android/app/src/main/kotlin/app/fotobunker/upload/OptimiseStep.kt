package app.fotobunker.upload

import app.fotobunker.optimise.FileByteSource
import app.fotobunker.optimise.OptimisedFiles
import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.OptimiserInput
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** The bytes to upload, with the item as it was saved for them. */
internal class PreparedUpload(
    val item: UploadItem,
    val source: ByteSource,
    val mime: String,
    /** The preset the bytes were optimised with; null when they are the original. */
    val preset: String?,
    /** Frees what no row keeps: a result that has no file in the optimise folder. */
    val discard: () -> Unit,
)

/**
 * Makes the bytes to upload. The file an optimiser made is kept on the item until the item is finished, so a retry
 * uploads the same bytes and resumes from the server's offset. It is reused only while it exists, has the size
 * that was saved, and the preset that would be used now is the one it was made with; otherwise it is deleted
 * together with the upload address that belonged to it, and the file is optimised again. The row is saved only
 * after the optimiser finished and the checksum was computed, so a half-written file is never reused.
 */
internal class OptimiseStep(
    private val media: MediaAccess,
    private val files: OptimisedFiles,
    private val photoOptimiser: Optimiser,
    private val videoOptimiser: Optimiser,
    private val presetName: suspend () -> String,
    private val save: suspend (UploadItem) -> UploadItem,
) {
    suspend fun prepare(
        start: UploadItem,
        onProgress: (Float) -> Unit,
    ): PreparedUpload {
        reuse(start)?.let { return it.also { onProgress(1f) } }
        val item = if (start.optimisedFile != null) drop(start) else start
        val optimiser = if (item.kind == MediaKind.PHOTO) photoOptimiser else videoOptimiser
        val output = optimiser.optimise(OptimiserInput(media.open(item.sourceUri), item.mime), onProgress)
        var handedOver = false
        try {
            // A new file cannot continue an upload of an earlier one, and has its own checksum.
            val source = output.source
            val file = if (!output.isOriginal && source is FileByteSource) source.file else null
            val context = currentCoroutineContext()
            val sha =
                if (output.isOriginal) {
                    item.sha256
                } else {
                    output.source.open(0).use { stream -> Sha256Hasher.hex(stream) { context.ensureActive() } }
                }
            val saved =
                save(
                    item.copy(
                        optimisedBytes = output.source.length,
                        uploadSha256 = sha,
                        width = output.width ?: item.width,
                        height = output.height ?: item.height,
                        hdr = output.hdr ?: item.hdr,
                        uploadUrl = item.uploadUrl.takeIf { output.isOriginal },
                        optimisedFile = file?.name,
                        optimisedMime = output.mime.takeIf { file != null },
                        optimisedPreset = output.preset.takeIf { file != null },
                    ),
                )
            handedOver = true
            return PreparedUpload(saved, output.source, output.mime, output.preset, discard = if (file == null) output.cleanup else ({}))
        } finally {
            if (!handedOver) output.cleanup()
        }
    }

    /** Whether the file kept for [item] is still there with the size it was saved with. */
    fun isIntact(item: UploadItem): Boolean {
        val file = item.optimisedFile?.let(files::resolve) ?: return false
        return file.isFile && file.length() == item.optimisedBytes
    }

    /**
     * Forgets the kept file, its upload address and its checksum, and puts the original's size back (the row held
     * the optimised file's); the item then optimises again. The row is saved before the file is deleted.
     */
    suspend fun drop(item: UploadItem): UploadItem {
        val details = media.inspect(item.sourceUri, item.kind)
        val dropped = save(item.withoutOptimised().copy(width = details.width, height = details.height, hdr = details.hdr))
        files.delete(item.optimisedFile)
        return dropped
    }

    private suspend fun reuse(item: UploadItem): PreparedUpload? {
        val file = item.optimisedFile?.let(files::resolve) ?: return null
        val mime = item.optimisedMime ?: return null
        val complete = isIntact(item) && item.sha256 != null && item.uploadSha256 != null
        if (!complete || item.optimisedPreset != presetName()) return null
        return PreparedUpload(item, FileByteSource(file), mime, item.optimisedPreset, discard = {})
    }
}
