package com.example.videoeditor.core.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.example.videoeditor.core.ffmpeg.CommandBuilder
import com.example.videoeditor.core.model.MediaInfo
import com.example.videoeditor.core.util.VideoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToLong

class MediaProbeException(
    message: String,
    val detail: String? = null
) : Exception(message)

class MediaProbe(private val context: Context) {

    suspend fun probe(uri: Uri): MediaInfo = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName = uri.lastPathSegment ?: "video"
        var size = 0L
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        displayName = cursor.getString(nameIndex)
                    }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        size = cursor.getLong(sizeIndex)
                    }
                }
            }
        }

        val safParameter = try {
            FFmpegKitConfig.getSafParameterForRead(context, uri)
        } catch (error: Throwable) {
            throw MediaProbeException("无法读取该视频，请重新选择文件", error.message)
        }
        probeInputArg(safParameter, uri, displayName, size)
    }

    suspend fun probeFile(file: File): MediaInfo = withContext(Dispatchers.IO) {
        probeInputArg(file.absolutePath, Uri.fromFile(file), file.name, file.length())
    }

    private fun probeInputArg(
        inputArg: String,
        uri: Uri,
        displayName: String,
        fallbackSize: Long
    ): MediaInfo {
        val command = "-v quiet -print_format json -show_format -show_streams " +
            CommandBuilder.quote(inputArg)
        val session = FFprobeKit.execute(command)
        val returnCode = session.returnCode
        if (returnCode == null || !ReturnCode.isSuccess(returnCode)) {
            throw MediaProbeException(
                "视频文件损坏或格式不受支持",
                session.output?.takeLast(800)
            )
        }

        val json = try {
            JSONObject(session.output.orEmpty())
        } catch (error: Throwable) {
            throw MediaProbeException("无法解析视频信息", error.message)
        }
        val format = json.optJSONObject("format")
        val streams = json.optJSONArray("streams") ?: JSONArray()

        var videoStream: JSONObject? = null
        var hasAudio = false
        for (index in 0 until streams.length()) {
            val stream = streams.optJSONObject(index) ?: continue
            when (stream.optString("codec_type")) {
                "video" -> {
                    if (videoStream == null && !isAttachedPicture(stream)) {
                        videoStream = stream
                    }
                }

                "audio" -> hasAudio = true
            }
        }

        val video = videoStream ?: throw MediaProbeException("文件中没有可用的视频画面")
        val width = video.optInt("width", 0)
        val height = video.optInt("height", 0)
        if (width <= 0 || height <= 0) {
            throw MediaProbeException("无法识别视频分辨率")
        }

        val avgFps = VideoMath.parseFrameRate(video.optString("avg_frame_rate"))
        val rFps = VideoMath.parseFrameRate(video.optString("r_frame_rate"))
        val fps = when {
            avgFps in 1.0..240.0 -> avgFps
            rFps in 1.0..240.0 -> rFps
            else -> 30.0
        }

        val durationSec = format?.optString("duration")?.toDoubleOrNull()
            ?: video.optString("duration")?.toDoubleOrNull()
            ?: 0.0
        if (!durationSec.isFinite() || durationSec <= 0.0) {
            throw MediaProbeException("视频时长无效，无法处理")
        }

        val rotation = parseRotation(video)
        val (displayWidth, displayHeight) = VideoMath.displayDimensions(width, height, rotation)
        val parsedSize = format?.optString("size")?.toLongOrNull() ?: 0L
        val finalSize = if (fallbackSize > 0L) fallbackSize else parsedSize

        return MediaInfo(
            uri = uri,
            displayName = displayName,
            durationMs = (durationSec * 1000.0).roundToLong(),
            width = displayWidth,
            height = displayHeight,
            rotationDegrees = rotation,
            fps = fps,
            hasAudio = hasAudio,
            sizeBytes = finalSize
        )
    }

    private fun isAttachedPicture(stream: JSONObject): Boolean {
        val disposition = stream.optJSONObject("disposition") ?: return false
        return disposition.optInt("attached_pic", 0) == 1
    }

    private fun parseRotation(video: JSONObject): Int {
        val tags = video.optJSONObject("tags")
        val tagRotation = tags?.optString("rotate")?.toIntOrNull()
        if (tagRotation != null) {
            return VideoMath.normalizeRotation(tagRotation)
        }
        val sideData = video.optJSONArray("side_data_list")
        if (sideData != null) {
            for (index in 0 until sideData.length()) {
                val item = sideData.optJSONObject(index) ?: continue
                val rotation = item.optString("rotation").toIntOrNull()
                if (rotation != null) {
                    return VideoMath.normalizeRotation(rotation)
                }
            }
        }
        return 0
    }
}
