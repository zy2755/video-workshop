package com.example.videoeditor.feature.extract

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.videoeditor.core.model.ExtractMode
import com.example.videoeditor.core.model.ImageFormat
import com.example.videoeditor.core.model.MediaInfo
import com.example.videoeditor.core.model.TaskType
import com.example.videoeditor.core.util.VideoMath
import com.example.videoeditor.ui.components.FeatureScaffold
import com.example.videoeditor.ui.components.MediaInfoCard
import com.example.videoeditor.ui.components.TaskProgressCard
import com.example.videoeditor.ui.components.rememberSingleVideoPicker
import java.util.Locale

@Composable
fun ExtractScreen(
    viewModel: ExtractViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeTask by viewModel.activeTask.collectAsStateWithLifecycle()
    val latestTasks by viewModel.latestTasks.collectAsStateWithLifecycle()
    val extractTask = latestTasks[TaskType.EXTRACT]
    val anyActive = activeTask?.isActive == true

    val snackbarHostState = remember { SnackbarHostState() }
    val picker = rememberSingleVideoPicker(
        onPicked = viewModel::selectVideo,
        onError = viewModel::showMessage
    )

    LaunchedEffect(uiState.message) {
        uiState.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    val info = uiState.info
    val interval = uiState.intervalText.toDoubleOrNull()?.takeIf {
        it.isFinite() &&
            it >= ExtractViewModel.MIN_INTERVAL &&
            it <= ExtractViewModel.MAX_INTERVAL
    }
    val intervalError = if (uiState.mode == ExtractMode.INTERVAL && interval == null) {
        "请输入 0.05–3600 之间的秒数"
    } else {
        null
    }
    val estimatedFrames = info?.let {
        VideoMath.estimateFrameCount(
            durationMs = it.durationMs,
            mode = uiState.mode,
            intervalSec = interval ?: 1.0,
            fps = it.fps
        )
    } ?: 0
    val perImageBytes = info?.let {
        VideoMath.estimateImageBytes(it.width, it.height, uiState.format)
    } ?: 0L
    val estimatedBytes = estimatedFrames.toLong() * perImageBytes
    val requiredBytes = VideoMath.estimateExtractRequiredBytes(estimatedFrames, perImageBytes)
    val availableBytes = remember(
        info?.uri,
        uiState.format,
        uiState.mode,
        uiState.intervalText,
        extractTask?.progress?.phase
    ) {
        viewModel.availableStorageBytes()
    }
    val hasEnoughSpace = info != null && estimatedFrames > 0 && requiredBytes <= availableBytes
    val canStart = info != null &&
        !uiState.probing &&
        !anyActive &&
        intervalError == null &&
        estimatedFrames > 0 &&
        hasEnoughSpace

    FeatureScaffold(
        title = "逐帧提取",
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
                    EmptyExtractCard(
                        enabled = !anyActive,
                        onPick = { picker.launch(arrayOf("video/*")) }
                    )
                }
            } else {
                when {
                    uiState.probing -> {
                        item {
                            LoadingCard(text = "正在读取视频信息…")
                        }
                    }

                    info == null -> {
                        item {
                            ErrorCard(
                                message = uiState.probeError ?: "无法读取该视频",
                                enabled = !anyActive,
                                onRetry = { picker.launch(arrayOf("video/*")) }
                            )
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
                                    text = "提取设置",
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
                            ExtractOptionsCard(
                                mode = uiState.mode,
                                intervalText = uiState.intervalText,
                                intervalValue = interval,
                                intervalError = intervalError,
                                format = uiState.format,
                                enabled = !anyActive,
                                onModeChange = viewModel::setMode,
                                onIntervalTextChange = viewModel::setIntervalText,
                                onIntervalPreset = viewModel::selectIntervalPreset,
                                onFormatChange = viewModel::setFormat
                            )
                        }
                        item {
                            EstimateCard(
                                estimatedFrames = estimatedFrames,
                                estimatedBytes = estimatedBytes,
                                requiredBytes = requiredBytes,
                                availableBytes = availableBytes,
                                hasEnoughSpace = hasEnoughSpace,
                                largeCount = estimatedFrames > ExtractViewModel.LARGE_FRAME_THRESHOLD
                            )
                        }
                        item {
                            val label = when {
                                intervalError != null -> "请先修正提取间隔"
                                !hasEnoughSpace -> "存储空间不足"
                                anyActive -> "当前有任务进行中"
                                else -> "开始提取"
                            }
                            Button(
                                onClick = viewModel::requestStart,
                                enabled = canStart,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(label)
                            }
                        }
                    }
                }

                extractTask?.let { task ->
                    item {
                        TaskProgressCard(
                            task = task,
                            onCancel = viewModel::cancelActive,
                            onRetry = viewModel::retry,
                            onDismiss = viewModel::clearExtractTask,
                            onPreviewResult = null,
                            actionsEnabled = !anyActive
                        )
                    }
                }
            }
        }
    }

    if (uiState.showLargeConfirm) {
        AlertDialog(
            onDismissRequest = viewModel::dismissLargeConfirm,
            title = { Text("确认导出大量图片") },
            text = {
                Text(
                    "预计导出约 $estimatedFrames 张图片，可能占用较多时间与空间" +
                        "（约 ${VideoMath.formatBytes(estimatedBytes)}），是否继续？"
                )
            },
            confirmButton = {
                Button(onClick = viewModel::confirmLargeStart) {
                    Text("继续")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissLargeConfirm) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun EmptyExtractCard(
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
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "把画面导出成图片",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "支持按固定时间间隔提取，或逐帧导出 JPEG / PNG 图片序列。",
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
private fun LoadingCard(text: String) {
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
            Spacer(modifier = Modifier.width(12.dp))
            Text(text)
        }
    }
}

@Composable
private fun ErrorCard(
    message: String,
    enabled: Boolean,
    onRetry: () -> Unit
) {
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
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(onClick = onRetry, enabled = enabled) {
                    Text("重新选择")
                }
            }
        }
    }
}

@Composable
private fun ExtractOptionsCard(
    mode: ExtractMode,
    intervalText: String,
    intervalValue: Double?,
    intervalError: String?,
    format: ImageFormat,
    enabled: Boolean,
    onModeChange: (ExtractMode) -> Unit,
    onIntervalTextChange: (String) -> Unit,
    onIntervalPreset: (Double) -> Unit,
    onFormatChange: (ImageFormat) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "提取方式",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExtractMode.entries.forEach { item ->
                    FilterChip(
                        selected = mode == item,
                        onClick = { onModeChange(item) },
                        enabled = enabled,
                        label = { Text(item.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            if (mode == ExtractMode.INTERVAL) {
                Text(
                    text = "提取间隔",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.5, 1.0, 2.0, 5.0).forEach { preset ->
                        FilterChip(
                            selected = intervalValue == preset,
                            onClick = { onIntervalPreset(preset) },
                            enabled = enabled,
                            label = { Text(formatPreset(preset)) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = intervalText,
                    onValueChange = onIntervalTextChange,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = enabled,
                    singleLine = true,
                    label = { Text("自定义间隔（秒）") },
                    isError = intervalError != null,
                    supportingText = {
                        Text(intervalError ?: "范围 0.05–3600 秒")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            } else {
                Text(
                    text = "逐帧模式下，视频的每一帧都会输出为一张图片；数量约等于 时长 × 帧率。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "图片格式",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ImageFormat.entries.forEach { item ->
                    FilterChip(
                        selected = format == item,
                        onClick = { onFormatChange(item) },
                        enabled = enabled,
                        label = { Text(item.label) }
                    )
                }
            }
            if (format == ImageFormat.PNG) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "PNG 无损但单张体积较大，长视频建议使用 JPEG。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EstimateCard(
    estimatedFrames: Int,
    estimatedBytes: Long,
    requiredBytes: Long,
    availableBytes: Long,
    hasEnoughSpace: Boolean,
    largeCount: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "导出预估",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            EstimateRow("预计数量", "约 $estimatedFrames 张")
            EstimateRow("预计输出大小", VideoMath.formatBytes(estimatedBytes))
            EstimateRow("可用空间", VideoMath.formatBytes(availableBytes))
            if (!hasEnoughSpace) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "存储空间不足：需要预留约 ${VideoMath.formatBytes(requiredBytes)}，" +
                        "请清理空间或增大提取间隔。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            } else if (largeCount) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "图片数量超过 ${ExtractViewModel.LARGE_FRAME_THRESHOLD} 张，开始前会再次确认。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun EstimateRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun formatPreset(seconds: Double): String {
    return if (seconds % 1.0 == 0.0) {
        "${seconds.toLong()}s"
    } else {
        String.format(Locale.US, "%.1fs", seconds)
    }
}
