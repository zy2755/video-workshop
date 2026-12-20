package com.example.videoeditor.ui.components

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.videoeditor.core.model.ProcessingTask
import com.example.videoeditor.core.model.TaskPhase
import com.example.videoeditor.core.model.TaskRequest
import com.example.videoeditor.core.model.TaskType
import kotlin.math.roundToInt

@Composable
fun TaskProgressCard(
    task: ProcessingTask,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onPreviewResult: ((Uri) -> Unit)? = null,
    showPreviewAction: Boolean = true,
    actionsEnabled: Boolean = true
) {
    val context = LocalContext.current
    var detailExpanded by remember(task.id) { mutableStateOf(false) }
    val phase = task.progress.phase
    val isPreviewTask = task.type == TaskType.REVERSE_PREVIEW ||
        task.type == TaskType.MERGE_PREVIEW
    val containerColor = when (phase) {
        TaskPhase.SUCCESS -> MaterialTheme.colorScheme.secondaryContainer
        TaskPhase.FAILED -> MaterialTheme.colorScheme.errorContainer
        TaskPhase.CANCELLED -> MaterialTheme.colorScheme.surfaceVariant
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            when (phase) {
                TaskPhase.PREPARING,
                TaskPhase.PROCESSING,
                TaskPhase.SAVING -> {
                    val percent = (task.progress.progress * 100f).roundToInt().coerceIn(0, 100)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = activeTitle(task.type),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "$percent%",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { task.progress.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = task.progress.stageLabel,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    task.progress.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "可在后台继续",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(onClick = onCancel) {
                            Text("取消")
                        }
                    }
                }

                TaskPhase.SUCCESS -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = successTitle(task.type),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    task.outputLabel?.let { label ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    task.imageCount?.let { count ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "共 $count 张图片",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val outputUri = task.outputUri
                        if (showPreviewAction && outputUri != null) {
                            if (task.type == TaskType.EXTRACT) {
                                OutlinedButton(
                                    onClick = {
                                        val mime = (task.request as? TaskRequest.Extract)
                                            ?.format?.mimeType ?: "image/*"
                                        openExternal(context, outputUri, mime)
                                    },
                                    enabled = actionsEnabled
                                ) {
                                    Text("查看首张")
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            } else if (!isPreviewTask) {
                                Button(
                                    onClick = { onPreviewResult?.invoke(outputUri) },
                                    enabled = actionsEnabled && onPreviewResult != null
                                ) {
                                    Text("播放结果")
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                        }
                        TextButton(onClick = onDismiss, enabled = actionsEnabled) {
                            Text(if (isPreviewTask) "清除预览" else "关闭")
                        }
                    }
                }

                TaskPhase.FAILED -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${task.type.label}失败",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = task.errorMessage ?: "处理失败，请重试",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    if (!task.errorDetail.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            onClick = { detailExpanded = !detailExpanded },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                        ) {
                            Icon(
                                imageVector = if (detailExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (detailExpanded) "收起详情" else "查看详情")
                        }
                        AnimatedVisibility(visible = detailExpanded) {
                            Text(
                                text = task.errorDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (task.canRetry) {
                            Button(onClick = onRetry, enabled = actionsEnabled) {
                                Text("重试")
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        TextButton(onClick = onDismiss, enabled = actionsEnabled) {
                            Text("关闭")
                        }
                    }
                }

                TaskPhase.CANCELLED -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Cancel,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${task.type.label}已取消",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "已清理本次任务的临时文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (task.canRetry) {
                            Button(onClick = onRetry, enabled = actionsEnabled) {
                                Text("重试")
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        TextButton(onClick = onDismiss, enabled = actionsEnabled) {
                            Text("关闭")
                        }
                    }
                }
            }
        }
    }
}

private fun activeTitle(type: TaskType): String {
    return when (type) {
        TaskType.REVERSE_PREVIEW -> "正在生成倒放预览"
        TaskType.REVERSE_EXPORT -> "正在导出倒放视频"
        TaskType.MERGE_PREVIEW -> "正在生成合并预览"
        TaskType.MERGE -> "正在合并视频"
        TaskType.EXTRACT -> "正在提取画面"
    }
}

private fun successTitle(type: TaskType): String {
    return when (type) {
        TaskType.REVERSE_PREVIEW -> "倒放预览已生成"
        TaskType.REVERSE_EXPORT -> "倒放视频已导出"
        TaskType.MERGE_PREVIEW -> "合并预览已生成"
        TaskType.MERGE -> "视频合并完成"
        TaskType.EXTRACT -> "图片序列已导出"
    }
}

private fun openExternal(context: android.content.Context, uri: Uri, mimeType: String) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "没有可用的应用打开该文件", Toast.LENGTH_SHORT).show()
    }
}
