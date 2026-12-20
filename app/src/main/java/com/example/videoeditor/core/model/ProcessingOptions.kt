package com.example.videoeditor.core.model

data class TimeRange(val startSec: Double, val durationSec: Double)

enum class ExportResolution(
    val label: String,
    val maxShortSide: Int?,
    val maxLongSide: Int?
) {
    ORIGINAL("原始", null, null),
    P1080("1080p", 1080, 1920),
    P720("720p", 720, 1280)
}

enum class ExtractMode(val label: String) {
    INTERVAL("按间隔"),
    EVERY_FRAME("逐帧")
}

enum class ImageFormat(val label: String, val extension: String, val mimeType: String) {
    JPEG("JPEG（推荐）", "jpg", "image/jpeg"),
    PNG("PNG（无损）", "png", "image/png")
}
