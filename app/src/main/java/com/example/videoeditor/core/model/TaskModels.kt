package com.example.videoeditor.core.model

import android.net.Uri

enum class TaskType(val label: String) {
    REVERSE_PREVIEW("倒放预览"),
    REVERSE_EXPORT("倒放导出"),
    MERGE_PREVIEW("合并预览"),
    MERGE("视频合并"),
    EXTRACT("提取帧")
}

enum class TaskPhase {
    PREPARING,
    PROCESSING,
    SAVING,
    SUCCESS,
    FAILED,
    CANCELLED
}

data class TaskProgress(
    val phase: TaskPhase,
    val stageLabel: String,
    val progress: Float,
    val detail: String? = null
) {
    val isActive: Boolean
        get() = phase == TaskPhase.PREPARING ||
            phase == TaskPhase.PROCESSING ||
            phase == TaskPhase.SAVING
}

sealed interface TaskRequest {
    val type: TaskType

    data class ReversePreview(val uri: Uri) : TaskRequest {
        override val type: TaskType get() = TaskType.REVERSE_PREVIEW
    }

    data class ReverseExport(
        val uri: Uri,
        val resolution: ExportResolution
    ) : TaskRequest {
        override val type: TaskType get() = TaskType.REVERSE_EXPORT
    }

    data class MergePreview(val uris: List<Uri>) : TaskRequest {
        override val type: TaskType get() = TaskType.MERGE_PREVIEW
    }

    data class Merge(val uris: List<Uri>) : TaskRequest {
        override val type: TaskType get() = TaskType.MERGE
    }

    data class Extract(
        val uri: Uri,
        val mode: ExtractMode,
        val intervalSec: Double,
        val format: ImageFormat
    ) : TaskRequest {
        override val type: TaskType get() = TaskType.EXTRACT
    }
}

data class ProcessingTask(
    val id: String,
    val type: TaskType,
    val request: TaskRequest,
    val progress: TaskProgress = TaskProgress(
        phase = TaskPhase.PREPARING,
        stageLabel = "准备中",
        progress = 0f
    ),
    val outputUri: Uri? = null,
    val outputLabel: String? = null,
    val imageCount: Int? = null,
    val errorMessage: String? = null,
    val errorDetail: String? = null,
    val canRetry: Boolean = false,
    val startedAtMs: Long = System.currentTimeMillis()
) {
    val isActive: Boolean get() = progress.isActive
}
