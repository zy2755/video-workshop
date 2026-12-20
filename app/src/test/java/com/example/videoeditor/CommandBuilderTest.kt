package com.example.videoeditor

import com.example.videoeditor.core.ffmpeg.CommandBuilder
import com.example.videoeditor.core.ffmpeg.MergeProfile
import com.example.videoeditor.core.model.ExportResolution
import com.example.videoeditor.core.model.ExtractMode
import com.example.videoeditor.core.model.ImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CommandBuilderTest {

    @Test
    fun reversePlanSplitsLongVideoAndKeepsChunksBounded() {
        val plan = CommandBuilder.buildReversePlan(
            sourceWidth = 1280,
            sourceHeight = 720,
            durationMs = 60_000L,
            sourceFps = 30.0,
            resolution = ExportResolution.ORIGINAL,
            isPreview = false
        )
        assertEquals(1280, plan.width)
        assertEquals(720, plan.height)
        assertEquals(30.0, plan.fps, 0.001)
        assertTrue(plan.chunkDurationSec in CommandBuilder.MIN_CHUNK_SEC..CommandBuilder.MAX_CHUNK_SEC)
        assertTrue(plan.chunks.size > 1)
        val total = plan.chunks.sumOf { it.durationSec }
        assertTrue(abs(total - 60.0) < 0.01)
        plan.chunks.forEachIndexed { index, chunk ->
            assertEquals(index * plan.chunkDurationSec, chunk.startSec, 0.001)
            assertTrue(chunk.durationSec > 0.0)
            assertTrue(chunk.durationSec <= plan.chunkDurationSec + 0.001)
        }
    }

    @Test
    fun reversePlanComputesPreviewAndExportDimensions() {
        val preview = CommandBuilder.buildReversePlan(
            sourceWidth = 3840,
            sourceHeight = 2160,
            durationMs = 6_000L,
            sourceFps = 30.0,
            resolution = null,
            isPreview = true
        )
        assertEquals(854, preview.width)
        assertEquals(480, preview.height)

        val export1080 = CommandBuilder.buildReversePlan(
            sourceWidth = 3840,
            sourceHeight = 2160,
            durationMs = 6_000L,
            sourceFps = 30.0,
            resolution = ExportResolution.P1080,
            isPreview = false
        )
        assertEquals(1920, export1080.width)
        assertEquals(1080, export1080.height)

        val portrait720 = CommandBuilder.buildReversePlan(
            sourceWidth = 1080,
            sourceHeight = 1920,
            durationMs = 6_000L,
            sourceFps = 30.0,
            resolution = ExportResolution.P720,
            isPreview = false
        )
        assertEquals(720, portrait720.width)
        assertEquals(1280, portrait720.height)

        val originalPortrait = CommandBuilder.buildReversePlan(
            sourceWidth = 1080,
            sourceHeight = 1920,
            durationMs = 6_000L,
            sourceFps = 30.0,
            resolution = ExportResolution.ORIGINAL,
            isPreview = false
        )
        assertEquals(1080, originalPortrait.width)
        assertEquals(1920, originalPortrait.height)
    }

    @Test
    fun reverseChunkCommandContainsReverseFiltersAndAudioOptions() {
        val plan = CommandBuilder.buildReversePlan(
            sourceWidth = 1280,
            sourceHeight = 720,
            durationMs = 6_000L,
            sourceFps = 30.0,
            resolution = ExportResolution.ORIGINAL,
            isPreview = false
        )
        val command = CommandBuilder.reverseChunkCommand(
            inputArg = "saf:123",
            outputPath = "/tmp/chunk_000000.mp4",
            plan = plan,
            chunkIndex = 0,
            hasAudio = true,
            crf = 22,
            audioBitrateKbps = 128
        )
        assertTrue(command.contains("reverse"))
        assertTrue(command.contains("areverse,apad"))
        assertTrue(command.contains("-map 0:a:0"))
        assertTrue(command.contains("libx264"))
        assertTrue(command.contains("fps=30.000"))
        assertTrue(command.contains("scale=1280:720"))
        assertTrue(command.contains("'saf:123'"))
        assertTrue(command.contains("-t "))

        val silent = CommandBuilder.reverseChunkCommand(
            inputArg = "saf:123",
            outputPath = "/tmp/chunk_000000.mp4",
            plan = plan,
            chunkIndex = 0,
            hasAudio = false,
            crf = 28,
            audioBitrateKbps = 96
        )
        assertFalse(silent.contains("areverse"))
        assertFalse(silent.contains("-c:a"))
        assertFalse(silent.contains("-map 0:a:0"))
    }

    @Test
    fun reverseConcatUsesReverseChunkOrder() {
        val plan = CommandBuilder.buildReversePlan(
            sourceWidth = 1280,
            sourceHeight = 720,
            durationMs = 60_000L,
            sourceFps = 30.0,
            resolution = ExportResolution.ORIGINAL,
            isPreview = false
        )
        val indices = CommandBuilder.reverseChunkIndices(plan)
        assertEquals(plan.chunks.indices.reversed().toList(), indices)
    }

    @Test
    fun concatFileContentEscapesSingleQuotes() {
        val content = CommandBuilder.concatFileContent(
            listOf("/tmp/a.mp4", "/tmp/it's.mp4")
        )
        assertTrue(content.contains("file '/tmp/a.mp4'"))
        assertTrue(content.contains("file '/tmp/it'\\''s.mp4'"))
    }

    @Test
    fun mergeProfileCapsResolutionAndFrameRate() {
        val landscape4k = CommandBuilder.buildMergeProfile(3840, 2160, 120.0, anyAudio = true)
        assertEquals(1920, landscape4k.width)
        assertEquals(1080, landscape4k.height)
        assertEquals(60.0, landscape4k.fps, 0.001)

        val portrait4k = CommandBuilder.buildMergeProfile(2160, 3840, 12.0, anyAudio = false)
        assertEquals(1080, portrait4k.width)
        assertEquals(1920, portrait4k.height)
        assertEquals(24.0, portrait4k.fps, 0.001)

        val small = CommandBuilder.buildMergeProfile(854, 480, 24.0, anyAudio = false)
        assertEquals(854, small.width)
        assertEquals(480, small.height)
        assertEquals(24.0, small.fps, 0.001)
    }

    @Test
    fun mergePreviewProfileUsesLowResolution() {
        val landscape = CommandBuilder.buildMergeProfile(
            1920, 1080, 30.0, anyAudio = true, isPreview = true
        )
        assertEquals(854, landscape.width)
        assertEquals(480, landscape.height)
        assertEquals(30.0, landscape.fps, 0.001)

        val portrait = CommandBuilder.buildMergeProfile(
            1080, 1920, 30.0, anyAudio = true, isPreview = true
        )
        assertEquals(480, portrait.width)
        assertEquals(854, portrait.height)

        val export = CommandBuilder.buildMergeProfile(
            1920, 1080, 30.0, anyAudio = true, isPreview = false
        )
        assertEquals(1920, export.width)
        assertEquals(1080, export.height)
    }

    @Test
    fun mergePreviewNormalizeUsesLowCrfAndAudioBitrate() {
        val profile = MergeProfile(width = 854, height = 480, fps = 30.0, hasAudio = true)
        val command = CommandBuilder.mergeNormalizeCommand(
            inputArg = "saf:1",
            outputPath = "/tmp/norm_0000.mp4",
            clipDurationSec = 4.0,
            profile = profile,
            clipHasAudio = true,
            crf = CommandBuilder.PREVIEW_CRF,
            audioBitrateKbps = CommandBuilder.PREVIEW_AUDIO_KBPS
        )
        assertTrue(command.contains("-crf 28"))
        assertTrue(command.contains("-b:a 96k"))
        assertTrue(command.contains("scale=854:480"))
        assertFalse(command.contains("-crf 23"))
    }

    @Test
    fun mergeNormalizeCommandHandlesMissingAudioWithSilence() {
        val profile = MergeProfile(width = 1280, height = 720, fps = 30.0, hasAudio = true)
        val silentClip = CommandBuilder.mergeNormalizeCommand(
            inputArg = "saf:1",
            outputPath = "/tmp/norm_0001.mp4",
            clipDurationSec = 5.0,
            profile = profile,
            clipHasAudio = false
        )
        assertTrue(silentClip.contains("anullsrc=channel_layout=stereo:sample_rate=48000"))
        assertTrue(silentClip.contains("-map 1:a:0"))
        assertTrue(silentClip.contains("apad"))
        assertTrue(silentClip.contains("-fps_mode cfr"))

        val audioClip = CommandBuilder.mergeNormalizeCommand(
            inputArg = "saf:2",
            outputPath = "/tmp/norm_0000.mp4",
            clipDurationSec = 4.0,
            profile = profile,
            clipHasAudio = true
        )
        assertTrue(audioClip.contains("-map 0:a:0"))
        assertFalse(audioClip.contains("anullsrc"))
        assertTrue(audioClip.contains("-c:a aac"))
    }

    @Test
    fun mergeNormalizeCommandOmitsAudioWhenNoClipHasAudio() {
        val profile = MergeProfile(width = 854, height = 480, fps = 24.0, hasAudio = false)
        val command = CommandBuilder.mergeNormalizeCommand(
            inputArg = "saf:3",
            outputPath = "/tmp/norm_0000.mp4",
            clipDurationSec = 3.0,
            profile = profile,
            clipHasAudio = false
        )
        assertFalse(command.contains("-af"))
        assertFalse(command.contains("-c:a"))
        assertFalse(command.contains("anullsrc"))
        assertTrue(command.contains("-map 0:v:0"))
    }

    @Test
    fun mergeEstimateIsPositive() {
        val profile = MergeProfile(width = 1920, height = 1080, fps = 30.0, hasAudio = true)
        assertTrue(CommandBuilder.mergeEstimatedBytes(60.0, profile) > 0L)
        assertEquals(0L, CommandBuilder.mergeEstimatedBytes(0.0, profile))
    }

    @Test
    fun extractCommandsSupportIntervalAndEveryFrame() {
        val intervalJpeg = CommandBuilder.extractCommand(
            inputArg = "saf:1",
            outputPattern = "/tmp/frame_%06d.jpg",
            mode = ExtractMode.INTERVAL,
            intervalSec = 0.5,
            format = ImageFormat.JPEG
        )
        assertTrue(intervalJpeg.contains("fps=1/0.5"))
        assertTrue(intervalJpeg.contains("format=yuvj420p"))
        assertTrue(intervalJpeg.contains("-q:v 2"))
        assertTrue(intervalJpeg.contains("-fps_mode passthrough"))

        val everyPng = CommandBuilder.extractCommand(
            inputArg = "saf:1",
            outputPattern = "/tmp/frame_%06d.png",
            mode = ExtractMode.EVERY_FRAME,
            intervalSec = 1.0,
            format = ImageFormat.PNG
        )
        assertFalse(everyPng.contains("fps=1/"))
        assertTrue(everyPng.contains("format=rgb24"))
        assertTrue(everyPng.contains("-c:v png"))
        assertTrue(everyPng.contains("-compression_level 6"))
    }
}
