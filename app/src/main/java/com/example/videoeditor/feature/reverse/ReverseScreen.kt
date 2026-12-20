package com.example.videoeditor.feature.reverse

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.videoeditor.core.ffmpeg.CommandBuilder
import com.example.videoeditor.core.model.ExportResolution
import com.example.videoeditor.core.model.MediaInfo
import com.example.videoeditor.core.model.TaskPhase
import com.example.videoeditor.core.model.TaskType
import com.example.videoeditor.ui.components.FeatureScaffold
import com.example.videoeditor.ui.components.MediaInfoCard
import com.example.videoeditor.ui.components.ResultPreviewDialog
import com.example.videoeditor.ui.components.TaskProgressCard
import com.example.videoeditor.ui.components.VideoPreview
import com.example.videoeditor.ui.components.rememberSingleVideoPicker
import kotlin.math.roundToInt

@Composable
fun ReverseScreen(
    viewModel: ReverseViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeTask by viewModel.activeTask.collectAsStateWithLifecycle()
    val latestTasks by viewModel.latestTasks.collectAsStateWithLifecycle()
    val previewTask = latestTasks[TaskType.REVERSE_PREVIEW]
    val exportTask = latestTasks[TaskType.REVERSE_EXPORT]
    val anyActive = activeTask?.isActive == true

    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val picker = rememberSingleVideoPicker(
        onPicked = viewModel::selectVideo,
        onError = viewModel::showMessage
    )

    var showReversed by remember { mutableStateOf(false) }
    var resultUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(uiState.message) {
        uiState.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    LaunchedEffect(uiState.selectedUri) {
        showReversed = false
    }

    LaunchedEffect(previewTask?.id, previewTask?.progress?.phase) {
        val phase = previewTask?.progress?.phase
        when {
            previewTask == null -> showReversed = false
            phase == TaskPhase.SUCCESS -> showReversed = true
            phase == TaskPhase.PREPARING || phase == TaskPhase.PROCESSING || phase == TaskPhase.SAVING -> showReversed = false
            phase == TaskPhase.FAILED || phase == TaskPhase.CANCELLED -> showReversed = false
        }
    }

    FeatureScaffold(
        title = "视频倒放",
        onBack = onBack,
        snackbarHostState = snackbarHostState
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (uiState.selectedUri == null) {
                item {
                    EmptyReverseCard(
                        enabled = !anyActive,
                        onPick = { picker.launch(arrayOf("video/*")) }
                    )
                }
            } else {
                val info = uiState.info
                when {
                    uiState.probing -> {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(20.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                    Spacer(modifier = Modifier.size(12.dp))
                                    Text("正在读取视频信息…")
                                }
                            }
                        }
                    }

                    info == null -> {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                )
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.ErrorOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                        Spacer(modifier = Modifier.size(8.dp))
                                        Text(
                                            text = uiState.probeError ?: "无法读取该视频",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = { picker.launch(arrayOf("video/*")) },
                                            enabled = !anyActive
                                        ) {
                                            Text("重新选择")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        item {
                            MediaInfoCard(info = info)
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (showReversed) "倒放预览" else "原片预览",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                TextButton(
                                    onClick = { picker.launch(arrayOf("video/*")) },
                                    enabled = !anyActive
                                ) {
                                    Text("更换视频")
                                }
                            }
                        }
                        item {
                            val previewReady = previewTask?.progress?.phase == TaskPhase.SUCCESS
                            val previewUri = if (showReversed && previewReady) {
                                previewTask?.outputUri
                            } else {
                                uiState.selectedUri
                            }
                            VideoPreview(
                                uri = previewUri,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(16.dp)),
                                autoPlay = showReversed && previewReady
                            )
                        }
                        if (previewTask?.progress?.phase == TaskPhase.SUCCESS) {
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = !showReversed,
                                        onClick = { showReversed = false },
                                        label = { Text("原片") }
                                    )
                                    FilterChip(
                                        selected = showReversed,
                                        onClick = { showReversed = true },
                                        label = { Text("倒放预览") }
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "倒放预览为 480p 低清版本，导出可保持更高清晰度。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        item {
                            ReverseActionsCard(
                                info = info,
                                selectedResolution = uiState.exportResolution,
                                anyActive = anyActive,
                                previewReady = previewTask?.progress?.phase == TaskPhase.SUCCESS,
                                onResolutionChange = viewModel::setResolution,
                                onGeneratePreview = viewModel::generatePreview,
                                onExport = viewModel::export
                            )
                        }
                    }
                }

                previewTask?.let { task ->
                    item {
                        TaskProgressCard(
                            task = task,
                            onCancel = viewModel::cancelActive,
                            onRetry = viewModel::retryPreview,
                            onDismiss = viewModel::clearPreviewTask,
                            showPreviewAction = false,
                            actionsEnabled = !anyActive
                        )
                    }
                }

                exportTask?.let { task ->
                    item {
                        TaskProgressCard(
                            task = task,
                            onCancel = viewModel::cancelActive,
                            onRetry = viewModel::retryExport,
                            onDismiss = viewModel::clearExportTask,
                            onPreviewResult = { resultUri = it },
                            actionsEnabled = !anyActive
                        )
                    }
                }
            }
        }
    }

    resultUri?.let { uri ->
        ResultPreviewDialog(
            uri = uri,
            onDismiss = { resultUri = null }
        )
    }
}

@Composable
private fun EmptyReverseCard(
    enabled: Boolean,
    onPick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Replay,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "把视频倒过来播放",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "选择本地视频后，先生成低清倒放预览，确认效果再导出完整视频。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(onClick = onPick, enabled = enabled) {
                Text("选择视频")
            }
        }
    }
}

@Composable
private fun ReverseActionsCard(
    info: MediaInfo,
    selectedResolution: ExportResolution,
    anyActive: Boolean,
    previewReady: Boolean,
    onResolutionChange: (ExportResolution) -> Unit,
    onGeneratePreview: () -> Unit,
    onExport: () -> Unit
) {
    val defaultResolution = remember(info) {
        when {
            info.durationMs > 30L * 60L * 1000L -> ExportResolution.P720
            info.shortSide > 1080 -> ExportResolution.P1080
            else -> ExportResolution.ORIGINAL
        }
    }
    val plan = remember(info, selectedResolution) {
        CommandBuilder.buildReversePlan(
            sourceWidth = info.width,
            sourceHeight = info.height,
            durationMs = info.durationMs,
            sourceFps = info.fps,
            resolution = selectedResolution,
            isPreview = false
        )
    }
    val chunkCount = plan.chunks.size
    val hint = when {
        selectedResolution == defaultResolution && defaultResolution == ExportResolution.P720 &&
            info.durationMs > 30L * 60L * 1000L -> "视频较长，默认按 720p 导出以保持稳定。"

        selectedResolution == defaultResolution && defaultResolution == ExportResolution.P1080 &&
            info.shortSide > 1080 -> "4K 视频默认按 1080p 导出以保持稳定。"

        else -> null
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "倒放预览",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "先生成 480p 低清预览，用来确认画面与声音的倒放效果。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onGeneratePreview,
                enabled = !anyActive,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (previewReady) "重新生成倒放预览" else "生成倒放预览")
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "导出倒放视频",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "分辨率",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportResolution.entries.forEach { resolution ->
                    FilterChip(
                        selected = selectedResolution == resolution,
                        onClick = { onResolutionChange(resolution) },
                        enabled = !anyActive,
                        label = { Text(resolution.label) }
                    )
                }
            }
            hint?.let {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "输出 ${plan.width}×${plan.height} · ${plan.fps.roundToInt()} fps · 将分 $chunkCount 段处理",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (chunkCount > CommandBuilder.LONG_VIDEO_CHUNK_WARNING) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "视频较长，将分 $chunkCount 段处理，耗时较长；建议选择 720p 或缩短视频。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onExport,
                enabled = !anyActive,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("导出倒放视频")
            }
        }
    }
}
