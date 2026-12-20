package com.example.videoeditor.core.ffmpeg

import com.example.videoeditor.core.model.ExportResolution
import com.example.videoeditor.core.model.ExtractMode
import com.example.videoeditor.core.model.ImageFormat
import com.example.videoeditor.core.model.TimeRange
import com.example.videoeditor.core.util.VideoMath
import java.util.Locale
import kotlin.math.min

data class ReversePlan(
    val width: Int,
    val height: Int,
    val fps: Double,
    val chunkDurationSec: Double,
    val chunks: List<TimeRange>,
    val totalDurationSec: Double
)

data class MergeProfile(
    val width: Int,
    val height: Int,
    val fps: Double,
    val hasAudio: Boolean
)

object CommandBuilder {

    const val PREVIEW_MAX_SHORT_SIDE = 480
    const val PREVIEW_MAX_LONG_SIDE = 854
    const val PREVIEW_CRF = 28
    const val PREVIEW_AUDIO_KBPS = 96

    const val EXPORT_CRF = 22
    const val EXPORT_AUDIO_KBPS = 128
    const val MERGE_CRF = 23
    const val MERGE_AUDIO_KBPS = 128

    const val REVERSE_MEMORY_BUDGET_BYTES = 192L * 1024 * 1024
    const val MIN_CHUNK_SEC = 0.5
    const val MAX_CHUNK_SEC = 8.0
    const val LONG_VIDEO_CHUNK_WARNING = 600

    fun quote(arg: String): String = "'" + arg.replace("'", "'\\''") + "'"

    fun number(value: Double, decimals: Int = 3): String {
        return String.format(Locale.US, "%.${decimals}f", value)
    }

    fun trimNumber(value: Double): String {
        val fixed = String.format(Locale.US, "%.4f", value).trimEnd('0').trimEnd('.')
        return fixed.ifEmpty { "0" }
    }

    fun previewDimensions(width: Int, height: Int): Pair<Int, Int> {
        return VideoMath.fitWithin(width, height, PREVIEW_MAX_SHORT_SIDE, PREVIEW_MAX_LONG_SIDE)
    }

    fun exportDimensions(width: Int, height: Int, resolution: ExportResolution): Pair<Int, Int> {
        return when (resolution) {
            ExportResolution.ORIGINAL -> VideoMath.originalEven(width, height)
            else -> VideoMath.fitWithin(
                width,
                height,
                resolution.maxShortSide ?: PREVIEW_MAX_SHORT_SIDE,
                resolution.maxLongSide ?: PREVIEW_MAX_LONG_SIDE
            )
        }
    }

    fun buildReversePlan(
        sourceWidth: Int,
        sourceHeight: Int,
        durationMs: Long,
        sourceFps: Double,
        resolution: ExportResolution? = null,
        isPreview: Boolean = false
    ): ReversePlan {
        val (targetWidth, targetHeight) = if (isPreview) {
            previewDimensions(sourceWidth, sourceHeight)
        } else {
            exportDimensions(sourceWidth, sourceHeight, resolution ?: ExportResolution.ORIGINAL)
        }
        val fps = if (sourceFps > 0.0 && sourceFps.isFinite()) {
            sourceFps.coerceIn(24.0, 60.0)
        } else {
            30.0
        }
        val frameBytes = targetWidth.toLong() * targetHeight.toLong() * 3L / 2L
        val chunkDurationSec = (
            REVERSE_MEMORY_BUDGET_BYTES.toDouble() /
                frameBytes.toDouble().coerceAtLeast(1.0) /
                fps
            ).coerceIn(MIN_CHUNK_SEC, MAX_CHUNK_SEC)
        val totalDurationSec = durationMs / 1000.0
        return ReversePlan(
            width = targetWidth,
            height = targetHeight,
            fps = fps,
            chunkDurationSec = chunkDurationSec,
            chunks = VideoMath.buildChunks(totalDurationSec, chunkDurationSec),
            totalDurationSec = totalDurationSec
        )
    }

    fun reverseChunkCommand(
        inputArg: String,
        outputPath: String,
        plan: ReversePlan,
        chunkIndex: Int,
        hasAudio: Boolean,
        crf: Int,
        audioBitrateKbps: Int
    ): String {
        val chunk = plan.chunks[chunkIndex]
        val fps = number(plan.fps)
        val videoFilter = buildString {
            append("fps=").append(fps)
            append(",scale=").append(plan.width).append(':').append(plan.height)
            append(":force_original_aspect_ratio=decrease")
            append(",pad=").append(plan.width).append(':').append(plan.height)
            append(":(ow-iw)/2:(oh-ih)/2:black")
            append(",reverse,format=yuv420p")
        }
        val command = StringBuilder()
        command.append("ffmpeg -hide_banner -nostdin -y -loglevel error")
        command.append(" -ss ").append(number(chunk.startSec))
        command.append(" -t ").append(number(chunk.durationSec))
        command.append(" -i ").append(quote(inputArg))
        command.append(" -vf ").append(quote(videoFilter))
        if (hasAudio) {
            command.append(" -af ").append(quote("areverse,apad"))
        }
        command.append(" -map 0:v:0")
        if (hasAudio) {
            command.append(" -map 0:a:0")
        }
        command.append(" -c:v libx264 -preset veryfast -crf ").append(crf)
        command.append(" -pix_fmt yuv420p -fps_mode cfr -r ").append(fps)
        if (hasAudio) {
            command.append(" -c:a aac -b:a ").append(audioBitrateKbps).append("k")
            command.append(" -ar 48000 -ac 2")
        }
        command.append(" -t ").append(number(chunk.durationSec))
        command.append(" -movflags +faststart ")
        command.append(quote(outputPath))
        return command.toString()
    }

    fun reverseChunkIndices(plan: ReversePlan): List<Int> {
        return plan.chunks.indices.reversed().toList()
    }

    fun concatFileContent(pathsInOrder: List<String>): String {
        return pathsInOrder.joinToString(separator = "\n", postfix = "\n") { path ->
            val escaped = path.replace("'", "'\\''")
            "file '$escaped'"
        }
    }

    fun concatCommand(listPath: String, outputPath: String): String {
        return "ffmpeg -hide_banner -nostdin -y -loglevel error" +
            " -f concat -safe 0 -i ${quote(listPath)}" +
            " -c copy -movflags +faststart ${quote(outputPath)}"
    }

    fun buildMergeProfile(
        firstWidth: Int,
        firstHeight: Int,
        firstFps: Double,
        anyAudio: Boolean,
        isPreview: Boolean = false
    ): MergeProfile {
        val (width, height) = if (isPreview) {
            previewDimensions(firstWidth, firstHeight)
        } else {
            VideoMath.fitWithin(firstWidth, firstHeight, 1080, 1920)
        }
        val fps = if (firstFps > 0.0 && firstFps.isFinite()) {
            firstFps.coerceIn(24.0, 60.0)
        } else {
            30.0
        }
        return MergeProfile(width = width, height = height, fps = fps, hasAudio = anyAudio)
    }

    fun mergeNormalizeCommand(
        inputArg: String,
        outputPath: String,
        clipDurationSec: Double,
        profile: MergeProfile,
        clipHasAudio: Boolean,
        crf: Int = MERGE_CRF,
        audioBitrateKbps: Int = MERGE_AUDIO_KBPS
    ): String {
        val fps = number(profile.fps)
        val duration = number(clipDurationSec)
        val videoFilter = buildString {
            append("scale=").append(profile.width).append(':').append(profile.height)
            append(":force_original_aspect_ratio=decrease")
            append(",pad=").append(profile.width).append(':').append(profile.height)
            append(":(ow-iw)/2:(oh-ih)/2:black")
            append(",fps=").append(fps)
            append(",format=yuv420p")
        }
        val addSilence = profile.hasAudio && !clipHasAudio
        val command = StringBuilder()
        command.append("ffmpeg -hide_banner -nostdin -y -loglevel error")
        command.append(" -i ").append(quote(inputArg))
        if (addSilence) {
            command.append(" -f lavfi -t ").append(duration)
            command.append(" -i 'anullsrc=channel_layout=stereo:sample_rate=48000'")
        }
        command.append(" -vf ").append(quote(videoFilter))
        if (profile.hasAudio) {
            command.append(" -af ").append(
                quote("aresample=48000,aformat=sample_fmts=fltp:channel_layouts=stereo,apad")
            )
        }
        command.append(" -map 0:v:0")
        if (profile.hasAudio) {
            command.append(if (addSilence) " -map 1:a:0" else " -map 0:a:0")
        }
        command.append(" -c:v libx264 -preset veryfast -crf ").append(crf)
        command.append(" -pix_fmt yuv420p -fps_mode cfr -r ").append(fps)
        if (profile.hasAudio) {
            command.append(" -c:a aac -b:a ").append(audioBitrateKbps).append("k")
            command.append(" -ar 48000 -ac 2")
        }
        command.append(" -t ").append(duration)
        command.append(" -movflags +faststart ")
        command.append(quote(outputPath))
        return command.toString()
    }

    fun mergeEstimatedBytes(totalDurationSec: Double, profile: MergeProfile): Long {
        if (totalDurationSec <= 0.0) return 0L
        val videoBytesPerSec = profile.width.toDouble() * profile.height.toDouble() *
            profile.fps * 0.07 / 8.0
        val audioBytesPerSec = if (profile.hasAudio) 16000.0 else 0.0
        return ((videoBytesPerSec + audioBytesPerSec) * totalDurationSec).toLong()
    }

    fun extractCommand(
        inputArg: String,
        outputPattern: String,
        mode: ExtractMode,
        intervalSec: Double,
        format: ImageFormat
    ): String {
        val videoFilter = when (format) {
            ImageFormat.JPEG -> {
                if (mode == ExtractMode.INTERVAL) {
                    "fps=1/${trimNumber(intervalSec)},format=yuvj420p"
                } else {
                    "format=yuvj420p"
                }
            }

            ImageFormat.PNG -> {
                if (mode == ExtractMode.INTERVAL) {
                    "fps=1/${trimNumber(intervalSec)},format=rgb24"
                } else {
                    "format=rgb24"
                }
            }
        }
        val command = StringBuilder()
        command.append("ffmpeg -hide_banner -nostdin -y -loglevel error")
        command.append(" -i ").append(quote(inputArg))
        command.append(" -vf ").append(quote(videoFilter))
        command.append(" -map 0:v:0 -an")
        when (format) {
            ImageFormat.JPEG -> command.append(" -q:v 2")
            ImageFormat.PNG -> command.append(" -c:v png -compression_level 6")
        }
        command.append(" -fps_mode passthrough -start_number 1 ")
        command.append(quote(outputPattern))
        return command.toString()
    }

    fun extractIntervalDisplay(intervalSec: Double): String {
        return trimNumber(intervalSec)
    }

    fun minChunkDuration(totalDurationSec: Double, chunkDurationSec: Double): Double {
        return min(totalDurationSec, chunkDurationSec)
    }
}
