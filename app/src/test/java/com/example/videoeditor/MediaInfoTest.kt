package com.example.videoeditor

import com.example.videoeditor.core.model.ExtractMode
import com.example.videoeditor.core.model.ImageFormat
import com.example.videoeditor.core.util.VideoMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaInfoTest {

    @Test
    fun parsesFractionalFrameRates() {
        assertEquals(30.0, VideoMath.parseFrameRate("30/1"), 0.0001)
        assertEquals(29.97002997, VideoMath.parseFrameRate("30000/1001"), 0.0001)
        assertEquals(23.976, VideoMath.parseFrameRate("24000/1001"), 0.001)
        assertEquals(0.0, VideoMath.parseFrameRate("0/0"), 0.0001)
        assertEquals(0.0, VideoMath.parseFrameRate("abc"), 0.0001)
        assertEquals(0.0, VideoMath.parseFrameRate(null), 0.0001)
    }

    @Test
    fun rotationSwapsDisplayDimensions() {
        assertEquals(1920 to 1080, VideoMath.displayDimensions(1920, 1080, 0))
        assertEquals(1080 to 1920, VideoMath.displayDimensions(1920, 1080, 90))
        assertEquals(1080 to 1920, VideoMath.displayDimensions(1920, 1080, -90))
        assertEquals(1920 to 1080, VideoMath.displayDimensions(1920, 1080, 180))
        assertEquals(1920 to 1080, VideoMath.displayDimensions(1920, 1080, 360))
    }

    @Test
    fun fitWithinDoesNotUpscaleAndReturnsEvenDimensions() {
        assertEquals(1280 to 720, VideoMath.fitWithin(1280, 720, 1080, 1920))
        assertEquals(854 to 480, VideoMath.fitWithin(1280, 720, 480, 854))
        assertEquals(854 to 480, VideoMath.fitWithin(853, 479, 480, 854))
        assertEquals(480 to 854, VideoMath.fitWithin(720, 1280, 480, 854))
        assertEquals(720 to 1280, VideoMath.fitWithin(1080, 1920, 720, 1280))
    }

    @Test
    fun buildsChunksCoveringWholeDuration() {
        val chunks = VideoMath.buildChunks(10.0, 3.0)
        assertEquals(4, chunks.size)
        assertEquals(0.0, chunks[0].startSec, 0.0001)
        assertEquals(3.0, chunks[0].durationSec, 0.0001)
        assertEquals(9.0, chunks[3].startSec, 0.0001)
        assertEquals(1.0, chunks[3].durationSec, 0.0001)
        assertEquals(10.0, chunks.sumOf { it.durationSec }, 0.0001)
        assertTrue(VideoMath.buildChunks(0.0, 3.0).isEmpty())
    }

    @Test
    fun formatsDurationAndBytes() {
        assertEquals("00:00", VideoMath.formatDuration(0))
        assertEquals("01:05", VideoMath.formatDuration(65_000))
        assertEquals("1:01:05", VideoMath.formatDuration(3_665_000))
        assertEquals("1.0 MB", VideoMath.formatBytes(1024L * 1024L))
    }

    @Test
    fun sanitizesFileNames() {
        assertEquals("my_video", VideoMath.sanitizeFileName("my/video"))
        assertEquals("video", VideoMath.sanitizeFileName("   "))
        assertEquals("a_b_c", VideoMath.sanitizeFileName("a:b*c"))
        assertEquals("demo", VideoMath.baseName("demo.mp4"))
    }

    @Test
    fun estimatesFrameCountsAndSpace() {
        assertEquals(
            6,
            VideoMath.estimateFrameCount(6_000L, ExtractMode.INTERVAL, 1.0, 30.0)
        )
        assertEquals(
            3,
            VideoMath.estimateFrameCount(6_000L, ExtractMode.INTERVAL, 2.0, 30.0)
        )
        assertEquals(
            180,
            VideoMath.estimateFrameCount(6_000L, ExtractMode.EVERY_FRAME, 1.0, 30.0)
        )
        assertEquals(
            0,
            VideoMath.estimateFrameCount(6_000L, ExtractMode.INTERVAL, 0.0, 30.0)
        )
        val jpeg = VideoMath.estimateImageBytes(1920, 1080, ImageFormat.JPEG)
        val png = VideoMath.estimateImageBytes(1920, 1080, ImageFormat.PNG)
        assertTrue(jpeg > 0L)
        assertTrue(png > jpeg)
        assertTrue(VideoMath.estimateExtractRequiredBytes(10, jpeg) > 10 * jpeg)
    }
}
