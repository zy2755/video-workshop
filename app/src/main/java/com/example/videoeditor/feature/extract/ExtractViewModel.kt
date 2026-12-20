package com.example.videoeditor.feature.extract

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.videoeditor.core.media.MediaProbeException
import com.example.videoeditor.core.model.ExtractMode
import com.example.videoeditor.core.model.ImageFormat
import com.example.videoeditor.core.model.MediaInfo
import com.example.videoeditor.core.model.ProcessingTask
import com.example.videoeditor.core.model.TaskRequest
import com.example.videoeditor.core.model.TaskType
import com.example.videoeditor.core.task.ProcessingCoordinator
import com.example.videoeditor.core.task.StartResult
import com.example.videoeditor.core.util.VideoMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExtractUiState(
    val selectedUri: Uri? = null,
    val info: MediaInfo? = null,
    val probing: Boolean = false,
    val probeError: String? = null,
    val mode: ExtractMode = ExtractMode.INTERVAL,
    val intervalText: String = "1",
    val format: ImageFormat = ImageFormat.JPEG,
    val message: String? = null,
    val showLargeConfirm: Boolean = false
)

class ExtractViewModel(private val coordinator: ProcessingCoordinator) : ViewModel() {

    private val _uiState = MutableStateFlow(ExtractUiState())
    val uiState: StateFlow<ExtractUiState> = _uiState.asStateFlow()

    val activeTask: StateFlow<ProcessingTask?> = coordinator.activeTask
    val latestTasks: StateFlow<Map<TaskType, ProcessingTask>> = coordinator.latestTasks

    init {
        restoreLatest()
    }

    private fun restoreLatest() {
        val task = coordinator.latestTasks.value[TaskType.EXTRACT] ?: return
        val request = task.request as? TaskRequest.Extract ?: return
        loadVideo(
            uri = request.uri,
            mode = request.mode,
            intervalSec = request.intervalSec,
            format = request.format,
            preferred = true
        )
    }

    fun selectVideo(uri: Uri) {
        if (isActiveTask()) {
            showMessage("当前有任务进行中，请先等待或取消")
            return
        }
        coordinator.clearTask(TaskType.EXTRACT)
        loadVideo(
            uri = uri,
            mode = ExtractMode.INTERVAL,
            intervalSec = 1.0,
            format = ImageFormat.JPEG,
            preferred = false
        )
    }

    private fun loadVideo(
        uri: Uri,
        mode: ExtractMode,
        intervalSec: Double,
        format: ImageFormat,
        preferred: Boolean
    ) {
        _uiState.update { state ->
            state.copy(
                selectedUri = uri,
                info = null,
                probing = true,
                probeError = null,
                mode = if (preferred) mode else ExtractMode.INTERVAL,
                intervalText = if (preferred) intervalToText(intervalSec) else "1",
                format = if (preferred) format else ImageFormat.JPEG,
                message = null,
                showLargeConfirm = false
            )
        }
        viewModelScope.launch {
            try {
                val info = coordinator.probeUri(uri)
                _uiState.update { state ->
                    if (state.selectedUri != uri) {
                        state
                    } else {
                        state.copy(info = info, probing = false, probeError = null)
                    }
                }
            } catch (error: MediaProbeException) {
                _uiState.update { state ->
                    if (state.selectedUri != uri) {
                        state
                    } else {
                        state.copy(
                            info = null,
                            probing = false,
                            probeError = error.message ?: "无法读取该视频，请重新选择"
                        )
                    }
                }
            } catch (error: Throwable) {
                _uiState.update { state ->
                    if (state.selectedUri != uri) {
                        state
                    } else {
                        state.copy(
                            info = null,
                            probing = false,
                            probeError = "无法读取该视频，请重新选择"
                        )
                    }
                }
            }
        }
    }

    fun setMode(mode: ExtractMode) {
        if (isActiveTask()) return
        _uiState.update { it.copy(mode = mode, showLargeConfirm = false, message = null) }
    }

    fun setIntervalText(raw: String) {
        if (isActiveTask()) return
        var filtered = raw.filter { it.isDigit() || it == '.' }
        val firstDot = filtered.indexOf('.')
        if (firstDot >= 0) {
            filtered = filtered.substring(0, firstDot + 1) +
                filtered.substring(firstDot + 1).replace(".", "")
        }
        _uiState.update {
            it.copy(
                intervalText = filtered.take(8),
                showLargeConfirm = false,
                message = null
            )
        }
    }

    fun selectIntervalPreset(seconds: Double) {
        if (isActiveTask()) return
        _uiState.update {
            it.copy(
                intervalText = intervalToText(seconds),
                showLargeConfirm = false,
                message = null
            )
        }
    }

    fun setFormat(format: ImageFormat) {
        if (isActiveTask()) return
        _uiState.update { it.copy(format = format, showLargeConfirm = false, message = null) }
    }

    fun intervalValue(): Double? {
        val state = _uiState.value
        val value = state.intervalText.toDoubleOrNull() ?: return null
        return value.takeIf { it.isFinite() && it >= MIN_INTERVAL && it <= MAX_INTERVAL }
    }

    fun intervalError(): String? {
        val state = _uiState.value
        if (state.mode != ExtractMode.INTERVAL) return null
        return if (intervalValue() == null) "请输入 0.05–3600 之间的秒数" else null
    }

    fun estimatedFrames(): Int {
        val state = _uiState.value
        val info = state.info ?: return 0
        val interval = intervalValue() ?: 1.0
        return VideoMath.estimateFrameCount(info.durationMs, state.mode, interval, info.fps)
    }

    fun estimatedOutputBytes(): Long {
        val state = _uiState.value
        val info = state.info ?: return 0L
        val frames = estimatedFrames()
        return frames.toLong() * VideoMath.estimateImageBytes(info.width, info.height, state.format)
    }

    fun estimatedRequiredBytes(): Long {
        val state = _uiState.value
        val info = state.info ?: return 0L
        val frames = estimatedFrames()
        return VideoMath.estimateExtractRequiredBytes(
            frames,
            VideoMath.estimateImageBytes(info.width, info.height, state.format)
        )
    }

    fun availableStorageBytes(): Long = coordinator.availableStorageBytes()

    fun hasEnoughSpace(): Boolean {
        val info = _uiState.value.info ?: return false
        if (info.durationMs <= 0) return false
        return estimatedRequiredBytes() <= availableStorageBytes()
    }

    fun canStart(): Boolean {
        val state = _uiState.value
        return state.info != null &&
            !state.probing &&
            !isActiveTask() &&
            intervalError() == null &&
            estimatedFrames() > 0 &&
            hasEnoughSpace()
    }

    fun requestStart() {
        val state = _uiState.value
        if (state.info == null) {
            showMessage("请先选择可用的视频")
            return
        }
        if (state.probing) {
            showMessage("正在读取视频信息，请稍候")
            return
        }
        if (isActiveTask()) {
            showMessage("当前有任务正在进行，请先等待或取消")
            return
        }
        val error = intervalError()
        if (error != null) {
            showMessage(error)
            return
        }
        val frames = estimatedFrames()
        if (frames <= 0) {
            showMessage("无法估算图片数量，请更换视频")
            return
        }
        if (estimatedRequiredBytes() > availableStorageBytes()) {
            showMessage("存储空间不足，请清理后重试或增大提取间隔")
            return
        }
        if (frames > LARGE_FRAME_THRESHOLD) {
            _uiState.update { it.copy(showLargeConfirm = true) }
            return
        }
        startNow()
    }

    fun confirmLargeStart() {
        _uiState.update { it.copy(showLargeConfirm = false) }
        startNow()
    }

    fun dismissLargeConfirm() {
        _uiState.update { it.copy(showLargeConfirm = false) }
    }

    private fun startNow() {
        val state = _uiState.value
        val info = state.info ?: return
        if (isActiveTask()) {
            showMessage("当前有任务正在进行，请先等待或取消")
            return
        }
        val interval = if (state.mode == ExtractMode.INTERVAL) {
            intervalValue() ?: return
        } else {
            1.0
        }
        if (estimatedRequiredBytes() > availableStorageBytes()) {
            showMessage("存储空间不足，请清理后重试或增大提取间隔")
            return
        }
        handleStart(
            coordinator.startTask(
                TaskRequest.Extract(
                    uri = info.uri,
                    mode = state.mode,
                    intervalSec = interval,
                    format = state.format
                )
            )
        )
    }

    fun retry() {
        handleStart(coordinator.retry(TaskType.EXTRACT))
    }

    fun cancelActive() {
        coordinator.cancelActive()
    }

    fun clearExtractTask() {
        if (coordinator.activeTask.value?.type == TaskType.EXTRACT &&
            coordinator.activeTask.value?.isActive == true
        ) {
            return
        }
        coordinator.clearTask(TaskType.EXTRACT)
    }

    fun showMessage(message: String) {
        _uiState.update { it.copy(message = message) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun handleStart(result: StartResult) {
        when (result) {
            is StartResult.Started -> clearMessage()
            StartResult.Busy -> showMessage("当前有任务正在进行，请先等待或取消")
            is StartResult.Invalid -> showMessage(result.message)
        }
    }

    private fun isActiveTask(): Boolean = coordinator.activeTask.value?.isActive == true

    private fun intervalToText(value: Double): String {
        if (!value.isFinite()) return "1"
        return if (value % 1.0 == 0.0) {
            value.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
        }
    }

    companion object {
        const val MIN_INTERVAL = 0.05
        const val MAX_INTERVAL = 3600.0
        const val LARGE_FRAME_THRESHOLD = 5000
    }
}
