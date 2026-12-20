package com.example.videoeditor.core.model

import android.net.Uri

data class MediaInfo(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int = 0,
    val fps: Double = 30.0,
    val hasAudio: Boolean = false,
    val sizeBytes: Long = 0L
) {
    val durationSec: Double get() = durationMs / 1000.0
    val shortSide: Int get() = minOf(width, height)
}
