package com.example.videoeditor.core.util

import com.example.videoeditor.core.model.ExtractMode
import com.example.videoeditor.core.model.ImageFormat
import com.example.videoeditor.core.model.TimeRange
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object VideoMath {

    fun parseFrameRate(raw: String?): Double {
        if (raw.isNullOrBlank()) return 0.0
        val text = raw.trim()
        return try {
            if (text.contains('/')) {
                val parts = text.split('/')
                val num = parts[0].toDoubleOrNull() ?: return 0.0
                val den = parts.getOrNull(1)?.toDoubleOrNull() ?: return 0.0
                if (den <= 0.0) 0.0 else num / den
            } else {
                text.toDoubleOrNull() ?: 0.0
            }
        } catch (_: Exception) {
            0.0
        }.let { if (it.isFinite() && it > 0.0) it else 0.0 }
    }

    fun normalizeRotation(rotation: Int): Int {
        val normalized = ((rotation % 360) + 360) % 360
        return when (normalized) {
            90, 180, 270 -> normalized
            else -> 0
        }
    }

    fun displayDimensions(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> {
        val rotation = normalizeRotation(rotationDegrees)
        return if (rotation == 90 || rotation == 270) {
            height to width
        } else {
            width to height
        }
    }

    fun even(value: Int): Int {
        val positive = max(value, 2)
        return ((positive + 1) / 2) * 2
    }

    /**
     * 等比缩放到限制范围内，不放大；返回偶数宽高。
     */
    fun fitWithin(width: Int, height: Int, maxShortSide: Int, maxLongSide: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return even(width) to even(height)
        val shortSide = min(width, height).toDouble()
        val longSide = max(width, height).toDouble()
        val scale = min(
            1.0,
            min(maxShortSide / shortSide, maxLongSide / longSide)
        )
        return even((width * scale).roundToInt()) to even((height * scale).roundToInt())
    }

    fun originalEven(width: Int, height: Int): Pair<Int, Int> {
        return even(width) to even(height)
    }

    fun formatDuration(durationMs: Long): String {
        val totalSec = max(0L, durationMs) / 1000
        val hours = totalSec / 3600
        val minutes = (totalSec % 3600) / 60
        val seconds = totalSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024
        val gb = mb * 1024
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun baseName(displayName: String): String {
        val trimmed = displayName.trim()
        if (trimmed.isEmpty()) return "video"
        val index = trimmed.lastIndexOf('.')
        val base = if (index > 0) trimmed.substring(0, index) else trimmed
        return sanitizeFileName(base)
    }

    fun sanitizeFileName(name: String, fallback: String = "video"): String {
        val cleaned = name
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
        val limited = if (cleaned.length > 48) cleaned.take(48).trim() else cleaned
        return limited.ifEmpty { fallback }
    }

    fun timestamp(nowMs: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMs))
    }

    fun buildChunks(durationSec: Double, chunkSec: Double): List<TimeRange> {
        if (durationSec <= 0.0) return emptyList()
        if (chunkSec <= 0.0) return listOf(TimeRange(0.0, durationSec))
        val count = ceil(durationSec / chunkSec).toInt().coerceAtLeast(1)
        return (0 until count).mapNotNull { index ->
            val start = index * chunkSec
            if (start >= durationSec - 1e-4) {
                null
            } else {
                val duration = min(chunkSec, durationSec - start)
                if (duration <= 1e-4) null else TimeRange(start, duration)
            }
        }
    }

    fun estimateFrameCount(
        durationMs: Long,
        mode: ExtractMode,
        intervalSec: Double,
        fps: Double
    ): Int {
        val durationSec = durationMs / 1000.0
        if (durationSec <= 0.0) return 0
        return when (mode) {
            ExtractMode.INTERVAL -> {
                if (intervalSec <= 0.0) 0
                else max(1, ceil(durationSec / intervalSec).toInt())
            }

            ExtractMode.EVERY_FRAME -> {
                val safeFps = if (fps > 0.0 && fps.isFinite()) fps else 30.0
                max(1, (durationSec * safeFps).roundToInt())
            }
        }
    }

    fun estimateImageBytes(width: Int, height: Int, format: ImageFormat): Long {
        val pixels = max(1L, width.toLong() * height.toLong())
        return when (format) {
            ImageFormat.JPEG -> (pixels * 0.35).toLong().coerceAtLeast(64L * 1024)
            ImageFormat.PNG -> (pixels * 3.0).toLong().coerceAtLeast(128L * 1024)
        }
    }

    /**
     * 提取阶段临时帧与相册副本同时存在，按约 2.2 倍估算并预留 150 MB 余量。
     */
    fun estimateExtractRequiredBytes(estimatedFrames: Int, perImageBytes: Long): Long {
        val raw = estimatedFrames.toDouble() * perImageBytes.toDouble()
        return (raw * 2.2 + 150.0 * 1024.0 * 1024.0).toLong()
    }
}
