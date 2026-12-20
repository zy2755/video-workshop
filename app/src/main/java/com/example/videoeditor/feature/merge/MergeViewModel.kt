package com.example.videoeditor.feature.merge

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.videoeditor.core.media.MediaProbeException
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
import java.util.UUID

data class MergeItem(
    val id: String,
    val uri: Uri,
    val info: MediaInfo? = null,
    val probing: Boolean = true,
    val error: String? = null
)

data class MergeUiState(
    val items: List<MergeItem> = emptyList(),
    val message: String? = null
)

class MergeViewModel(private val coordinator: ProcessingCoordinator) : ViewModel() {

    private val _uiState = MutableStateFlow(MergeUiState())
    val uiState: StateFlow<MergeUiState> = _uiState.asStateFlow()

    val activeTask: StateFlow<ProcessingTask?> = coordinator.activeTask
    val latestTasks: StateFlow<Map<TaskType, ProcessingTask>> = coordinator.latestTasks

    init {
        restoreLatest()
    }

    private fun restoreLatest() {
        val latest = coordinator.latestTasks.value
        val task = listOfNotNull(
            latest[TaskType.MERGE],
            latest[TaskType.MERGE_PREVIEW]
        ).maxByOrNull { it.startedAtMs } ?: return
        val uris = when (val request = task.request) {
            is TaskRequest.Merge -> request.uris
            is TaskRequest.MergePreview -> request.uris
            else -> return
        }
        addItems(uris, clearExisting = true)
    }

    fun addVideos(uris: List<Uri>) {
        if (isActiveTask()) {
            showMessage("当前有任务进行中，请先等待或取消")
            return
        }
        invalidatePreview()
        addItems(uris, clearExisting = false)
    }

    private fun addItems(uris: List<Uri>, clearExisting: Boolean) {
        if (uris.isEmpty()) return
        val newItems = uris.map { uri ->
            MergeItem(id = UUID.randomUUID().toString(), uri = uri)
        }
        _uiState.update { state ->
            if (clearExisting) {
                state.copy(items = newItems, message = null)
            } else {
                state.copy(items = state.items + newItems, message = null)
            }
        }
        newItems.forEach { item ->
            probeItem(item.id, item.uri)
        }
    }

    private fun probeItem(id: String, uri: Uri) {
        viewModelScope.launch {
            try {
                val info = coordinator.probeUri(uri)
                updateItem(id) { item ->
                    item.copy(info = info, probing = false, error = null)
                }
            } catch (error: MediaProbeException) {
                updateItem(id) { item ->
                    item.copy(
                        info = null,
                        probing = false,
                        error = error.message ?: "无法读取该视频"
                    )
                }
            } catch (error: Throwable) {
                updateItem(id) { item ->
                    item.copy(info = null, probing = false, error = "无法读取该视频")
                }
            }
        }
    }

    private fun updateItem(id: String, transform: (MergeItem) -> MergeItem) {
        _uiState.update { state ->
            state.copy(items = state.items.map { item ->
                if (item.id == id) transform(item) else item
            })
        }
    }

    fun moveUp(id: String) {
        if (isActiveTask()) {
            showMessage("当前有任务进行中，请先等待或取消")
            return
        }
        invalidatePreview()
        _uiState.update { state ->
            val index = state.items.indexOfFirst { it.id == id }
            if (index <= 0) {
                state
            } else {
                val mutable = state.items.toMutableList()
                val item = mutable.removeAt(index)
                mutable.add(index - 1, item)
                state.copy(items = mutable)
            }
        }
    }

    fun moveDown(id: String) {
        if (isActiveTask()) {
            showMessage("当前有任务进行中，请先等待或取消")
            return
        }
        invalidatePreview()
        _uiState.update { state ->
            val index = state.items.indexOfFirst { it.id == id }
            if (index < 0 || index >= state.items.lastIndex) {
                state
            } else {
                val mutable = state.items.toMutableList()
                val item = mutable.removeAt(index)
                mutable.add(index + 1, item)
                state.copy(items = mutable)
            }
        }
    }

    fun remove(id: String) {
        if (isActiveTask()) {
            showMessage("当前有任务进行中，请先等待或取消")
            return
        }
        invalidatePreview()
        _uiState.update { state ->
            state.copy(items = state.items.filterNot { it.id == id })
        }
    }

    fun clearAll() {
        if (isActiveTask()) {
            showMessage("当前有任务进行中，请先等待或取消")
            return
        }
        coordinator.clearTask(TaskType.MERGE)
        coordinator.clearTask(TaskType.MERGE_PREVIEW)
        _uiState.update { it.copy(items = emptyList(), message = null) }
    }

    fun generatePreview() {
        if (isActiveTask()) {
            showMessage("当前有任务正在进行，请先等待或取消")
            return
        }
        val items = _uiState.value.items
        if (items.size < 2) {
            showMessage("至少选择 2 个视频")
            return
        }
        if (items.any { it.probing }) {
            showMessage("正在读取视频信息，请稍候")
            return
        }
        if (items.any { it.info == null }) {
            showMessage("列表中有无法读取的视频，请移除后重试")
            return
        }
        handleStart(coordinator.startTask(TaskRequest.MergePreview(items.map { it.uri })))
    }

    fun startMerge() {
        if (isActiveTask()) {
            showMessage("当前有任务正在进行，请先等待或取消")
            return
        }
        val items = _uiState.value.items
        if (items.size < 2) {
            showMessage("至少选择 2 个视频")
            return
        }
        if (items.any { it.probing }) {
            showMessage("正在读取视频信息，请稍候")
            return
        }
        if (items.any { it.info == null }) {
            showMessage("列表中有无法读取的视频，请移除后重试")
            return
        }
        handleStart(coordinator.startTask(TaskRequest.Merge(items.map { it.uri })))
    }

    fun retryPreview() {
        handleStart(coordinator.retry(TaskType.MERGE_PREVIEW))
    }

    fun retry() {
        handleStart(coordinator.retry(TaskType.MERGE))
    }

    fun cancelActive() {
        coordinator.cancelActive()
    }

    fun clearMergeTask() {
        if (coordinator.activeTask.value?.type == TaskType.MERGE &&
            coordinator.activeTask.value?.isActive == true
        ) {
            return
        }
        coordinator.clearTask(TaskType.MERGE)
    }

    fun clearPreviewTask() {
        if (coordinator.activeTask.value?.type == TaskType.MERGE_PREVIEW &&
            coordinator.activeTask.value?.isActive == true
        ) {
            return
        }
        coordinator.clearTask(TaskType.MERGE_PREVIEW)
    }

    private fun invalidatePreview() {
        coordinator.clearTask(TaskType.MERGE_PREVIEW)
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
