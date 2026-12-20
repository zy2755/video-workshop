package com.example.videoeditor.core.ffmpeg

data class UserFacingError(
    val message: String,
    val detail: String? = null,
    val canRetry: Boolean = true
)

class FfmpegCommandException(val output: String) : Exception("FFmpeg 执行失败")

object FfmpegErrorMapper {

    fun map(rawOutput: String?, cancelled: Boolean = false): UserFacingError {
        if (cancelled) {
            return UserFacingError(
                message = "已取消任务",
                detail = null,
                canRetry = true
            )
        }
        val text = rawOutput.orEmpty()
        val lower = text.lowercase()
        val detail = text.trim().takeLast(1200).ifEmpty { null }

        return when {
            lower.contains("no space left on device") ||
                lower.contains("enospc") -> UserFacingError(
                message = "存储空间不足，请清理后重试",
                detail = detail,
                canRetry = true
            )

            lower.contains("permission denied") ||
                lower.contains("no such file or directory") ||
                lower.contains("operation not permitted") -> UserFacingError(
                message = "无法读取该视频，请重新选择文件",
                detail = detail,
                canRetry = false
            )

            lower.contains("moov atom not found") ||
                lower.contains("invalid data found") ||
                lower.contains("invalid data when processing input") ||
                lower.contains("could not find codec parameters") ||
                lower.contains("no video stream") -> UserFacingError(
                message = "视频文件损坏或格式不受支持",
                detail = detail,
                canRetry = false
            )

            lower.contains("decoder not found") ||
                lower.contains("unknown decoder") ||
                lower.contains("unsupported codec") ||
                lower.contains("codec not found") -> UserFacingError(
                message = "该视频编码暂不支持，请换一个视频",
                detail = detail,
                canRetry = false
            )

            lower.contains("cannot allocate memory") ||
                lower.contains("out of memory") ||
                lower.contains("not enough memory") -> UserFacingError(
                message = "视频过大，建议选择 720p 导出或缩短视频",
                detail = detail,
                canRetry = true
            )

            else -> UserFacingError(
                message = "处理失败，请重试或更换视频",
                detail = detail,
                canRetry = true
            )
        }
    }
}
