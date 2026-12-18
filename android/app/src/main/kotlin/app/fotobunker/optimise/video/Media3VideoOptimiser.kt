package app.fotobunker.optimise.video

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.ExportException
import app.fotobunker.optimise.OptimisePreset
import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.OptimiserInput
import app.fotobunker.optimise.OptimiserOutput
import app.fotobunker.optimise.photo.resultIsSmaller
import app.fotobunker.upload.ByteSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/**
 * Shrinks a video to the current preset with Media3 Transformer: HEVC (10-bit when the source is HDR), the preset's
 * size and bitrate, the frame rate and the audio unchanged. The source is copied into [workDirectory] (the cache
 * folder) because the Transformer reads files, and the result is written there too. The original is uploaded instead
 * when the phone cannot encode it (HEVC, or 10-bit HEVC for an HDR video), when the export fails, or when the result is
 * not smaller. Everything is streamed, so a long video never sits in memory.
 */
@OptIn(UnstableApi::class)
class Media3VideoOptimiser(
    private val context: Context,
    private val workDirectory: File,
    private val preset: suspend () -> OptimisePreset,
) : Optimiser {
    override suspend fun optimise(
        input: OptimiserInput,
        onProgress: (Float) -> Unit,
    ): OptimiserOutput =
        withContext(Dispatchers.IO) {
            val original = OptimiserOutput(input.source, input.mime, isOriginal = true)
            if (!input.mime.startsWith("video/")) return@withContext original.also { onProgress(1f) }
            val settings = preset()
            workDirectory.mkdirs()
            val copy = File(workDirectory, "original-${UUID.randomUUID()}")
            val made = File(workDirectory, "video-${UUID.randomUUID()}.mp4")
            var keep = false
            try {
                input.source.open(0).use { stream -> FileOutputStream(copy).use { stream.copyTo(it) } }
                onProgress(COPIED)
                currentCoroutineContext().ensureActive()
                val info = probeVideo(copy) ?: return@withContext original
                val hdr = hdrColorInfo(info)
                if (!canEncodeHevc(hdr)) return@withContext original
                val target = videoTarget(info.width, info.height, info.frameRate, settings)
                val result =
                    exportHevc(context, copy, made, target, keepHdr = hdr != null) { onProgress(COPIED + (1f - COPIED) * it) }
                currentCoroutineContext().ensureActive()
                if (result.videoMimeType != MimeTypes.VIDEO_H265 || !resultIsSmaller(made.length(), input.source.length)) {
                    return@withContext original
                }
                keep = true
                OptimiserOutput(
                    source = FileByteSource(made),
                    mime = "video/mp4",
                    isOriginal = false,
                    width = target.width,
                    height = target.height,
                    hdr = hdr != null,
                    preset = settings.name,
                    cleanup = { made.delete() },
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: ExportException) {
                original
            } catch (error: IOException) {
                original
            } catch (error: RuntimeException) {
                // Transformer and the codecs report some failures (an unsupported file, a codec that stops) this way.
                original
            } finally {
                copy.delete()
                if (!keep) made.delete()
                onProgress(1f)
            }
        }

    private companion object {
        const val COPIED = 0.05f
    }
}

private class FileByteSource(
    private val file: File,
) : ByteSource {
    override val length: Long = file.length()

    override fun open(offset: Long): InputStream =
        file.inputStream().also {
            if (it.skip(offset) != offset) {
                it.close()
                throw IOException("The file is shorter than its length")
            }
        }
}
