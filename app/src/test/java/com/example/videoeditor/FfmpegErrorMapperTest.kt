package com.example.videoeditor

import com.example.videoeditor.core.ffmpeg.FfmpegErrorMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegErrorMapperTest {

    @Test
    fun mapsCancelledTask() {
        val error = FfmpegErrorMapper.map("anything", cancelled = true)
        assertEquals("已取消任务", error.message)
        assertTrue(error.canRetry)
    }

    @Test
    fun mapsStorageErrors() {
        val error = FfmpegErrorMapper.map("av_interleaved_write_frame(): No space left on device")
        assertTrue(error.message.contains("存储空间不足"))
        assertTrue(error.canRetry)
    }

    @Test
    fun mapsUnreadableFileErrors() {
        val error = FfmpegErrorMapper.map("saf:12: Permission denied")
        assertTrue(error.message.contains("无法读取"))
        assertFalse(error.canRetry)
    }

    @Test
    fun mapsCorruptOrUnsupportedFileErrors() {
        val corrupt = FfmpegErrorMapper.map("moov atom not found")
        assertTrue(corrupt.message.contains("损坏"))
        assertFalse(corrupt.canRetry)

        val unsupported = FfmpegErrorMapper.map("Unknown decoder 'hevc_foo'")
        assertTrue(unsupported.message.contains("编码"))
        assertFalse(unsupported.canRetry)
    }

    @Test
    fun mapsMemoryErrors() {
        val error = FfmpegErrorMapper.map("Cannot allocate memory")
        assertTrue(error.message.contains("720p"))
        assertTrue(error.canRetry)
    }

    @Test
    fun fallsBackToGenericMessage() {
        val error = FfmpegErrorMapper.map("some unexpected failure")
        assertTrue(error.message.contains("处理失败"))
        assertTrue(error.canRetry)
        assertEquals("some unexpected failure", error.detail)
    }
}
