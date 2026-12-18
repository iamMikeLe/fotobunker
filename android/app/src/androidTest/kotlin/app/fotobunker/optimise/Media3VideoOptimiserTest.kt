package app.fotobunker.optimise

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EncoderUtil
import androidx.test.platform.app.InstrumentationRegistry
import app.fotobunker.optimise.video.Media3VideoOptimiser
import app.fotobunker.optimise.video.hdrColorInfo
import app.fotobunker.optimise.video.probeVideo
import app.fotobunker.upload.ByteSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

// Instrumented tests run on dex, which does not allow spaces in names, so these are camelCase.
// The tests that encode need a phone (or emulator) with an HEVC encoder, and the HDR one a 10-bit HEVC encoder; without
// one they are skipped, and the original-is-uploaded tests still run.
@OptIn(UnstableApi::class)
class Media3VideoOptimiserTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var work: File
    private val balanced = BuiltInPresets.balanced

    @Before
    fun makeFolder() {
        work = File(instrumentation.targetContext.cacheDir, "video-optimiser-test-${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun removeFolder() {
        work.deleteRecursively()
    }

    private fun optimiser(preset: OptimisePreset = balanced) =
        Media3VideoOptimiser(instrumentation.targetContext, File(work, "out").apply { mkdirs() }) { preset }

    private fun sampleCopy(name: String): File =
        File(work, name).also { target ->
            instrumentation.context.assets
                .open(name)
                .use { input -> target.outputStream().use { input.copyTo(it) } }
        }

    private fun sourceOf(file: File) =
        object : ByteSource {
            override val length = file.length()

            override fun open(offset: Long): InputStream = file.inputStream().also { it.skip(offset) }
        }

    private fun optimise(
        file: File,
        preset: OptimisePreset = balanced,
        onProgress: (Float) -> Unit = {},
    ): OptimiserOutput = runBlocking { optimiser(preset).optimise(OptimiserInput(sourceOf(file), "video/mp4"), onProgress) }

    private fun outputFile(output: OptimiserOutput): File {
        val file = File(work, "result.mp4")
        output.source.open(0).use { input -> FileOutputStream(file).use { input.copyTo(it) } }
        return file
    }

    private fun canEncodeHevc() = EncoderUtil.getSupportedEncoders(MimeTypes.VIDEO_H265).isNotEmpty()

    private fun canEncodeHdr(file: File): Boolean {
        val color = probeVideo(file)?.let { hdrColorInfo(it) } ?: return false
        return EncoderUtil.getSupportedEncodersForHdrEditing(MimeTypes.VIDEO_H265, color).isNotEmpty()
    }

    private fun track(
        file: File,
        prefix: String,
    ): MediaFormat {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            return (0 until extractor.trackCount)
                .map { extractor.getTrackFormat(it) }
                .first { checkNotNull(it.getString(MediaFormat.KEY_MIME)).startsWith(prefix) }
        } finally {
            extractor.release()
        }
    }

    private fun metadata(
        file: File,
        key: Int,
    ): String? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.path)
            return retriever.extractMetadata(key)
        } finally {
            retriever.release()
        }
    }

    // The ISO 6709 text can be written with different padding, so the numbers are compared.
    private fun location(file: File): List<Float>? =
        metadata(file, MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let { text ->
            Regex("[+-][0-9.]+").findAll(text).map { it.value.toFloat() }.toList()
        }

    @Test
    fun hdrSampleBecomes1440pTenBitHevcAt60FpsSmallerWithTheSameAudio() {
        val original = sampleCopy("video-4k60-hdr.mp4")
        assumeTrue("no 10-bit HEVC encoder on this device", canEncodeHdr(original))

        val output = optimise(original)

        assertFalse(output.isOriginal)
        assertEquals("video/mp4", output.mime)
        assertTrue(output.source.length < original.length())
        assertEquals(listOf(2560, 1440, true, "balanced"), listOf(output.width, output.height, output.hdr, output.preset))
        val result = outputFile(output)
        val video = track(result, "video/")
        assertEquals(MimeTypes.VIDEO_H265, video.getString(MediaFormat.KEY_MIME))
        assertEquals(2560, video.getInteger(MediaFormat.KEY_WIDTH))
        assertEquals(1440, video.getInteger(MediaFormat.KEY_HEIGHT))
        assertEquals(MediaFormat.COLOR_TRANSFER_HLG, video.getInteger(MediaFormat.KEY_COLOR_TRANSFER))
        assertEquals(60f, checkNotNull(probeVideo(result)).frameRate, 1f)
        val before = track(original, "audio/")
        val after = track(result, "audio/")
        assertEquals(before.getString(MediaFormat.KEY_MIME), after.getString(MediaFormat.KEY_MIME))
        assertEquals(before.getInteger(MediaFormat.KEY_SAMPLE_RATE), after.getInteger(MediaFormat.KEY_SAMPLE_RATE))
        assertEquals(before.getInteger(MediaFormat.KEY_CHANNEL_COUNT), after.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
        assertTrue(checkNotNull(metadata(result, MediaMetadataRetriever.METADATA_KEY_DATE)).startsWith("20240615"))
        output.cleanup()
        assertTrue(File(work, "out").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun portraitVideoStaysPortraitAndUprightAtTheShortSideOfThePreset() {
        assumeTrue("no HEVC encoder on this device", canEncodeHevc())
        val original = sampleCopy("video-portrait.mp4")
        // 1080 x 1920 when shown; the preset's short side is 720 and its bitrate low enough to be smaller than the file.
        val preset = balanced.copy(videoHeightPixels = 720, videoBitrate30fps = BitrateRange(2.0, 2.0))

        val output = optimise(original, preset)

        assertFalse(output.isOriginal)
        assertEquals(720 to 1280, output.width to output.height)
        val result = outputFile(output)
        val shown = checkNotNull(probeVideo(result))
        assertEquals(720 to 1280, shown.width to shown.height)
        assertEquals(30f, shown.frameRate, 1f)
        assertEquals(false, output.hdr)
        assertTrue(checkNotNull(metadata(result, MediaMetadataRetriever.METADATA_KEY_DATE)).startsWith("20240615T1032"))
        output.cleanup()
    }

    @Test
    fun locationIsKept() {
        assumeTrue("no HEVC encoder on this device", canEncodeHevc())
        val withLocation = withLocation(sampleCopy("video-portrait.mp4"))
        assertNotNull(location(withLocation))

        val output = optimise(withLocation, balanced.copy(videoHeightPixels = 720, videoBitrate30fps = BitrateRange(2.0, 2.0)))

        assertFalse(output.isOriginal)
        assertEquals(location(withLocation), location(outputFile(output)))
        output.cleanup()
    }

    @Test
    fun aResultThatIsNotSmallerIsNotUsed() {
        assumeTrue("no HEVC encoder on this device", canEncodeHevc())
        val original = sampleCopy("video-portrait.mp4")

        // 12 Mbps is more than this 6 Mbps sample has, so the original is kept.
        val output = optimise(original)

        assertTrue(output.isOriginal)
        assertTrue(File(work, "out").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun anHdrVideoIsUploadedAsItIsWhenTheDeviceCannotEncodeTenBitHevc() {
        val original = sampleCopy("video-4k60-hdr.mp4")
        assumeTrue("this device can encode 10-bit HEVC", !canEncodeHdr(original))

        val output = optimise(original)

        assertTrue(output.isOriginal)
        assertTrue(File(work, "out").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aHighFrameRateVideoIsSlowMotionAndUploadedAsItIs() {
        assumeTrue("no HEVC encoder on this device", canEncodeHevc())
        // The 30 fps sample played 4 times faster is a 120 fps clip.
        val fast = withLocation(sampleCopy("video-portrait.mp4"), frameRateFactor = 4)
        assertTrue(checkNotNull(probeVideo(fast)).isSlowMotion)

        val output = optimise(fast, balanced.copy(videoHeightPixels = 720, videoBitrate30fps = BitrateRange(2.0, 2.0)))

        assertTrue(output.isOriginal)
        assertTrue(File(work, "out").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aFileThatIsNotAVideoIsUploadedAsItIs() {
        val garbage = File(work, "garbage.mp4").apply { writeBytes(ByteArray(2048) { it.toByte() }) }

        val output = optimise(garbage)

        assertTrue(output.isOriginal)
        assertTrue(File(work, "out").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun cancellingStopsTheExportAndLeavesNoFiles() {
        assumeTrue("no HEVC encoder on this device", canEncodeHevc())
        val original = sampleCopy("video-portrait.mp4")
        val preset = balanced.copy(videoHeightPixels = 720, videoBitrate30fps = BitrateRange(2.0, 2.0))
        var cancelled = false
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val job =
                async(Dispatchers.Default) {
                    optimiser(preset).optimise(OptimiserInput(sourceOf(original), "video/mp4")) { if (it > 0.1f) started.complete(Unit) }
                }
            started.await()
            job.cancelAndJoin()
            cancelled = job.isCancelled
        }
        assumeTrue("the export finished before it could be cancelled", cancelled)
        assertTrue(File(work, "out").listFiles().orEmpty().isEmpty())
    }

    // MediaMuxer is how a camera app would write the location, so the test source gets it the same way.
    private fun withLocation(
        source: File,
        frameRateFactor: Int = 1,
    ): File {
        val target = File(work, "located.mp4")
        val extractor = MediaExtractor().apply { setDataSource(source.path) }
        val muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer.setLocation(52.5f, 13.4f)
        val tracks = (0 until extractor.trackCount).associateWith { muxer.addTrack(extractor.getTrackFormat(it)) }
        muxer.start()
        val buffer = ByteBuffer.allocate(4 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        tracks.forEach { (index, muxed) ->
            extractor.selectTrack(index)
            while (true) {
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                info.presentationTimeUs = extractor.sampleTime / frameRateFactor
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(muxed, buffer, info)
                extractor.advance()
            }
            extractor.unselectTrack(index)
        }
        muxer.stop()
        muxer.release()
        extractor.release()
        return target
    }
}
