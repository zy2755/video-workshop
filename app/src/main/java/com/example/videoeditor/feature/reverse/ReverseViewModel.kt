package com.example.videoeditor.feature.reverse

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.videoeditor.core.media.MediaProbeException
import com.example.videoeditor.core.model.ExportResolution
import com.example.videoeditor.core.model.MediaInfo
import com.example.videoeditor.core.model.ProcessingTask
import com.example.videoeditor.core.model.TaskRequest
import com.example.videoeditor.core.model.TaskType
import com.example.videoeditor.core.task.ProcessingCoordinator
import com.example.videoeditor.core.task.StartResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReverseUiState(
    val selectedUri: Uri? = null,
    val info: MediaInfo? = null,
    val probing: Boolean = false,
    val probeError: String? = null,
    val exportResolution: ExportResolution = ExportResolution.ORIGINAL,
    val message: String? = null
)

class ReverseViewModel(private val coordinator: ProcessingCoordinator) : ViewModel() {

    private val _uiState = MutableStateFlow(ReverseUiState())
    val uiState: StateFlow<ReverseUiState> = _uiState.asStateFlow()

    val activeTask: StateFlow<ProcessingTask?> = coordinator.activeTask
    val latestTasks: StateFlow<Map<TaskType, ProcessingTask>> = coordinator.latestTasks

    init {
        restoreLatest()
    }

    private fun restoreLatest() {
        val latest = coordinator.latestTasks.value
        val task = listOfNotNull(
            latest[TaskType.REVERSE_EXPORT],
            latest[TaskType.REVERSE_PREVIEW]
        ).maxByOrNull { it.startedAtMs } ?: return
        val request = task.request
        val uri = when (request) {
            is TaskRequest.ReversePreview -> request.uri
            is TaskRequest.ReverseExport -> request.uri
            else -> return
        }
        val preferredResolution = (request as? TaskRequest.ReverseExport)?.resolution
        loadVideo(uri, preferredResolution)
    }

    fun selectVideo(uri: Uri) {
        if (isActiveTask()) {
            showMessage("当前有任务进行中，请先等待或取消")
            return
        }
        coordinator.clearTask(TaskType.REVERSE_PREVIEW)
        coordinator.clearTask(TaskType.REVERSE_EXPORT)
        loadVideo(uri, null)
    }

    private fun loadVideo(uri: Uri, preferredResolution: ExportResolution?) {
        _uiState.update {
            it.copy(
                selectedUri = uri,
                info = null,
                probing = true,
                probeError = null,
                exportResolution = preferredResolution ?: ExportResolution.ORIGINAL,
                message = null
            )
        }
        viewModelScope.launch {
            try {
                val info = coordinator.probeUri(uri)
                val resolution = preferredResolution ?: defaultResolutionFor(info)
                _uiState.update { state ->
                    if (state.selectedUri != uri) {
                        state
                    } else {
                        state.copy(
                            info = info,
                            probing = false,
                            probeError = null,
                            exportResolution = resolution
                        )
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

    private fun defaultResolutionFor(info: MediaInfo): ExportResolution {
        return when {
            info.durationMs > 30L * 60L * 1000L -> ExportResolution.P720
            info.shortSide > 1080 -> ExportResolution.P1080
            else -> ExportResolution.ORIGINAL
        }
    }

    fun setResolution(resolution: ExportResolution) {
        if (isActiveTask()) return
        _uiState.update { it.copy(exportResolution = resolution) }
    }

    fun generatePreview() {
        val info = _uiState.value.info
        if (info == null) {
            showMessage("请先选择可用的视频")
            return
        }
        handleStart(coordinator.startTask(TaskRequest.ReversePreview(info.uri)))
    }

    fun export() {
        val state = _uiState.value
        val info = state.info
        if (info == null) {
            showMessage("请先选择可用的视频")
            return
        }
        handleStart(
            coordinator.startTask(
                TaskRequest.ReverseExport(
                    uri = info.uri,
                    resolution = state.exportResolution
                )
            )
        )
    }

    fun retryPreview() {
        handleStart(coordinator.retry(TaskType.REVERSE_PREVIEW))
    }

    fun retryExport() {
        handleStart(coordinator.retry(TaskType.REVERSE_EXPORT))
    }

    fun cancelActive() {
        coordinator.cancelActive()
    }

    fun clearPreviewTask() {
        if (coordinator.activeTask.value?.type == TaskType.REVERSE_PREVIEW &&
            coordinator.activeTask.value?.isActive == true
        ) {
            return
        }
        coordinator.clearTask(TaskType.REVERSE_PREVIEW)
    }

    fun clearExportTask() {
        if (coordinator.activeTask.value?.type == TaskType.REVERSE_EXPORT &&
            coordinator.activeTask.value?.isActive == true
        ) {
            return
        }
        coordinator.clearTask(TaskType.REVERSE_EXPORT)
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
}
