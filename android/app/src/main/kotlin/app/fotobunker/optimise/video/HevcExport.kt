package app.fotobunker.optimise.video

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The colour description of an HDR video, or null when [info] is not HDR. */
@OptIn(UnstableApi::class)
internal fun hdrColorInfo(info: VideoInfo): ColorInfo? {
    if (!info.isHdr) return null
    val transfer = if (info.colorTransfer == MediaFormat.COLOR_TRANSFER_HLG) C.COLOR_TRANSFER_HLG else C.COLOR_TRANSFER_ST2084
    return ColorInfo
        .Builder()
        .setColorSpace(C.COLOR_SPACE_BT2020)
        .setColorRange(C.COLOR_RANGE_LIMITED)
        .setColorTransfer(transfer)
        .build()
}

/** Whether this phone can encode HEVC, and for an [hdr] colour description, 10-bit HEVC with it. */
@OptIn(UnstableApi::class)
internal fun canEncodeHevc(hdr: ColorInfo?): Boolean =
    if (hdr == null) {
        EncoderUtil.getSupportedEncoders(MimeTypes.VIDEO_H265).isNotEmpty()
    } else {
        EncoderUtil.getSupportedEncodersForHdrEditing(MimeTypes.VIDEO_H265, hdr).isNotEmpty()
    }

/**
 * Transcodes [source] (a file or content URI) to HEVC in [destination] with a Media3 [Transformer]: the picture is scaled to [target]
 * (rotation turned into upright pixels first, so the displayed size is the target; Media3 may still write a rotation
 * flag, which players apply) and encoded as VBR; the audio is copied; HDR is kept when [keepHdr] (as 10-bit PQ or HLG;
 * HDR10+ dynamic metadata is not carried over). A [Transformer] must be used from one thread with a Looper, so every call on it
 * goes through the main thread; nothing here blocks it. Cancelling the coroutine cancels the export.
 * Throws [ExportException] when the export fails (an encoder that cannot do this is a failure, not a fallback).
 */
@OptIn(UnstableApi::class)
internal suspend fun exportHevc(
    context: Context,
    source: Uri,
    destination: File,
    target: VideoTarget,
    keepHdr: Boolean,
    onProgress: (Float) -> Unit,
): ExportResult =
    coroutineScope {
        val main = Handler(Looper.getMainLooper())
        var transformer: Transformer? = null
        val progress =
            launch {
                val holder = ProgressHolder()
                while (true) {
                    delay(PROGRESS_INTERVAL_MILLIS)
                    val value = withContext(Dispatchers.Main) { transformer?.let { progressOf(it, holder) } }
                    if (value != null) onProgress(value)
                }
            }
        try {
            suspendCancellableCoroutine { continuation ->
                main.post {
                    if (!continuation.isActive) return@post
                    try {
                        val listener =
                            object : Transformer.Listener {
                                override fun onCompleted(
                                    composition: Composition,
                                    exportResult: ExportResult,
                                ) = continuation.resume(exportResult)

                                override fun onError(
                                    composition: Composition,
                                    exportResult: ExportResult,
                                    exportException: ExportException,
                                ) = continuation.resumeWithException(exportException)
                            }
                        val built =
                            Transformer
                                .Builder(context)
                                .setVideoMimeType(MimeTypes.VIDEO_H265)
                                .setEncoderFactory(encoderFactory(context, target))
                                .addListener(listener)
                                .build()
                        transformer = built
                        built.start(composition(source, target, keepHdr), destination.path)
                    } catch (error: RuntimeException) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
                continuation.invokeOnCancellation { main.post { transformer?.cancel() } }
            }
        } catch (cancelled: CancellationException) {
            // The Transformer is stopped before the caller deletes its files, so it is not still writing to them.
            withContext(NonCancellable + Dispatchers.Main) { transformer?.cancel() }
            throw cancelled
        } finally {
            progress.cancel(CancellationException("The export is over"))
        }
    }

// VBR at the target bitrate; no fallback, so an encoder that cannot do this fails the export instead of quietly changing
// the codec, the size or the colours.
@OptIn(UnstableApi::class)
private fun encoderFactory(
    context: Context,
    target: VideoTarget,
) = DefaultEncoderFactory
    .Builder(context)
    .setRequestedVideoEncoderSettings(
        VideoEncoderSettings
            .Builder()
            .setBitrate(target.bitrate)
            .setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            .build(),
    ).setEnableFallback(false)
    .build()

@OptIn(UnstableApi::class)
private fun composition(
    source: Uri,
    target: VideoTarget,
    keepHdr: Boolean,
): Composition {
    val item =
        EditedMediaItem
            .Builder(MediaItem.fromUri(source))
            .setEffects(
                Effects(
                    emptyList(),
                    listOf(Presentation.createForWidthAndHeight(target.width, target.height, Presentation.LAYOUT_SCALE_TO_FIT)),
                ),
            ).build()
    return Composition
        .Builder(EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO)).addItem(item).build())
        .setTransmuxAudio(true)
        .setHdrMode(if (keepHdr) Composition.HDR_MODE_KEEP_HDR else Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
        .build()
}

// Null while the Transformer has no progress to report yet.
@OptIn(UnstableApi::class)
private fun progressOf(
    transformer: Transformer,
    holder: ProgressHolder,
): Float? = if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress / 100f else null

private const val PROGRESS_INTERVAL_MILLIS = 500L
