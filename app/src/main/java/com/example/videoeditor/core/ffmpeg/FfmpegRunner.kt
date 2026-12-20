package com.example.videoeditor.core.ffmpeg

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.Statistics
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

data class FfmpegResult(
    val success: Boolean,
    val cancelled: Boolean,
    val output: String,
    val returnCode: Int
)

class FfmpegRunner {

    private val activeSessionId = AtomicLong(-1L)
    private val cancelRequested = AtomicBoolean(false)

    fun cancel() {
        cancelRequested.set(true)
        val id = activeSessionId.get()
        if (id >= 0L) {
            FFmpegKit.cancel(id)
        }
    }

    fun reset() {
        cancelRequested.set(false)
        activeSessionId.set(-1L)
    }

    suspend fun run(
        command: String,
        onStatistics: (Statistics) -> Unit = {}
    ): FfmpegResult = suspendCancellableCoroutine { continuation ->
        val logBuffer = StringBuilder()
        // FFmpegKit 的 executeAsync 直接接收参数列表，不接受开头的 "ffmpeg" 可执行文件名。
        val ffmpegArgs = command.trim().removePrefix("ffmpeg ").trimStart()

        val session = FFmpegKit.executeAsync(
            ffmpegArgs,
            { completed: FFmpegSession ->
                activeSessionId.compareAndSet(completed.sessionId, -1L)
                val returnCode = completed.returnCode
                val output = buildString {
                    append(completed.output.orEmpty())
                    if (isEmpty() && logBuffer.isNotEmpty()) {
                        append(logBuffer)
                    }
                    if (isEmpty() && !completed.failStackTrace.isNullOrBlank()) {
                        append(completed.failStackTrace)
                    }
                }
                val result = FfmpegResult(
                    success = ReturnCode.isSuccess(returnCode),
                    cancelled = cancelRequested.get() || ReturnCode.isCancel(returnCode),
                    output = output,
                    returnCode = returnCode?.value ?: -1
                )
                if (!result.success && !result.cancelled) {
                    android.util.Log.w(
                        "FfmpegRunner",
                        "FFmpeg failed rc=${result.returnCode}: ${output.takeLast(4000)}"
                    )
                }
                if (continuation.isActive) {
                    continuation.resume(result)
                }
            },
            { log ->
                synchronized(logBuffer) {
                    if (logBuffer.length < 64_000) {
                        logBuffer.append(log.message.orEmpty()).append('\n')
                    }
                }
            },
            { statistics ->
                if (!cancelRequested.get()) {
                    onStatistics(statistics)
                }
            }
        )

        activeSessionId.set(session.sessionId)
        if (cancelRequested.get()) {
            FFmpegKit.cancel(session.sessionId)
        }
        continuation.invokeOnCancellation {
            cancelRequested.set(true)
            FFmpegKit.cancel(session.sessionId)
        }
    }
}
