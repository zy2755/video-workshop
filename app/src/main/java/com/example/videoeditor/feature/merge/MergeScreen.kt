package com.example.videoeditor.feature.merge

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.videoeditor.core.ffmpeg.CommandBuilder
import com.example.videoeditor.core.model.MediaInfo
import com.example.videoeditor.core.model.TaskPhase
import com.example.videoeditor.core.model.TaskType
import com.example.videoeditor.core.util.VideoMath
import com.example.videoeditor.ui.components.FeatureScaffold
import com.example.videoeditor.ui.components.ResultPreviewDialog
import com.example.videoeditor.ui.components.TaskProgressCard
import com.example.videoeditor.ui.components.VideoPreview
import com.example.videoeditor.ui.components.rememberMultiVideoPicker
import java.util.Locale

@Composable
fun MergeScreen(
    viewModel: MergeViewModel,
    onBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val activeTask by viewModel.activeTask.collectAsStateWithLifecycle()
    val latestTasks by viewModel.latestTasks.collectAsStateWithLifecycle()
    val previewTask = latestTasks[TaskType.MERGE_PREVIEW]
    val mergeTask = latestTasks[TaskType.MERGE]
    val anyActive = activeTask?.isActive == true
    val previewReady = previewTask?.progress?.phase == TaskPhase.SUCCESS

    val snackbarHostState = remember { SnackbarHostState() }
    val picker = rememberMultiVideoPicker(
        onPicked = viewModel::addVideos,
        onError = viewModel::showMessage
    )
    var resultUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(uiState.message) {
        uiState.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearMessage()
        }
    }

    FeatureScaffold(
        title = "视频合并",
        onBack = onBack,
        snackbarHostState = snackbarHostState
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                MergeRulesCard()
            }

            val items = uiState.items
            if (items.isEmpty()) {
                item {
                    EmptyMergeCard(
                        enabled = !anyActive,
                        onPick = { picker.launch(arrayOf("video/*")) }
                    )
                }
            } else {
                val totalDurationMs = items.sumOf { it.info?.durationMs ?: 0L }
                val allReady = items.none { it.probing } && items.all { it.info != null }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "已选 ${items.size} 个视频",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (allReady) {
                                    "总时长 ${VideoMath.formatDuration(totalDurationMs)}"
                                } else {
                                    "正在读取视频信息…"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = viewModel::clearAll,
                            enabled = !anyActive
                        ) {
                            Text("清空列表")
                        }
                    }
                }

                itemsIndexed(
                    items = items,
                    key = { _, item -> item.id }
                ) { index, item ->
                    MergeItemCard(
                        index = index,
                        item = item,
                        canMoveUp = index > 0,
                        canMoveDown = index < items.lastIndex,
                        enabled = !anyActive,
                        onMoveUp = { viewModel.moveUp(item.id) },
                        onMoveDown = { viewModel.moveDown(item.id) },
                        onRemove = { viewModel.remove(item.id) }
                    )
                }

                val canStart = items.size >= 2 &&
                    items.none { it.probing } && items.all { it.info != null }
                item {
                    MergePreviewCard(
                        firstInfo = items.firstOrNull()?.info,
                        canGenerate = canStart,
                        anyActive = anyActive,
                        previewReady = previewReady,
                        previewUri = previewTask?.outputUri.takeIf { previewReady },
                        onGeneratePreview = viewModel::generatePreview
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { picker.launch(arrayOf("video/*")) },
                            enabled = !anyActive,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(imageVector = Icons.Default.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("继续添加视频")
                        }
                        val startLabel = when {
                            items.size < 2 -> "至少选择 2 个视频"
                            items.any { it.probing } -> "正在读取视频信息…"
                            items.any { it.info == null } -> "请先移除无法读取的视频"
                            else -> "导出合并视频（${items.size} 个视频）"
                        }
                        Button(
                            onClick = viewModel::startMerge,
                            enabled = !anyActive && canStart,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(startLabel)
                        }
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

            mergeTask?.let { task ->
                item {
                    TaskProgressCard(
                        task = task,
                        onCancel = viewModel::cancelActive,
                        onRetry = viewModel::retry,
                        onDismiss = viewModel::clearMergeTask,
                        onPreviewResult = { resultUri = it },
                        actionsEnabled = !anyActive
                    )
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
private fun MergePreviewCard(
    firstInfo: MediaInfo?,
    canGenerate: Boolean,
    anyActive: Boolean,
    previewReady: Boolean,
    previewUri: Uri?,
    onGeneratePreview: () -> Unit
) {
    val previewRatio = remember(firstInfo?.width, firstInfo?.height) {
        val info = firstInfo
        if (info != null) {
            val (width, height) = CommandBuilder.previewDimensions(info.width, info.height)
            width.toFloat() / height.toFloat()
        } else {
            16f / 9f
        }
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "合并预览",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "按当前列表顺序生成低清预览，用来确认拼接顺序、画面与声音。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onGeneratePreview,
                enabled = !anyActive && canGenerate,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (previewReady) "重新生成合并预览" else "生成合并预览")
            }
            if (!canGenerate && !previewReady) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "选择至少 2 个可读取的视频后可生成预览。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (previewReady && previewUri != null) {
                Spacer(modifier = Modifier.height(12.dp))
                VideoPreview(
                    uri = previewUri,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(previewRatio)
                        .clip(RoundedCornerShape(12.dp)),
                    autoPlay = true
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "合并预览为低清版本（最高 480p），导出可保持更高清晰度。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MergeRulesCard() {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "合并规则",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "• 按列表顺序拼接，可用上移 / 下移调整顺序\n" +
                    "• 以第一个视频画幅为基准，其他视频等比缩放并留黑边\n" +
                    "• 长边上限 1920，帧率取第一个视频并限制在 24–60 fps\n" +
                    "• 音频统一为 AAC 48 kHz 双声道；无音轨片段自动补静音\n" +
                    "• 可先生成低清合并预览，确认顺序和效果后再导出",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptyMergeCard(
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
                    imageVector = Icons.Default.Merge,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "把多个视频拼在一起",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "一次选择 2 个或更多视频，按选择顺序拼接，也可以之后调整顺序。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(onClick = onPick, enabled = enabled) {
                Text("选择视频（可多选）")
            }
        }
    }
}

@Composable
private fun MergeItemCard(
    index: Int,
    item: MergeItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    enabled: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.info?.displayName ?: item.uri.lastPathSegment ?: "视频",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val meta = when {
                    item.probing -> "正在读取信息…"
                    item.error != null -> item.error
                    item.info != null -> with(item.info) {
                        "${VideoMath.formatDuration(durationMs)} · ${width}×${height} · " +
                            String.format(Locale.US, "%.1f fps", fps) +
                            if (hasAudio) "" else " · 无音轨"
                    }

                    else -> "无法读取"
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.error != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onMoveUp,
                enabled = enabled && canMoveUp
            ) {
                Icon(imageVector = Icons.Default.ArrowUpward, contentDescription = "上移")
            }
            IconButton(
                onClick = onMoveDown,
                enabled = enabled && canMoveDown
            ) {
                Icon(imageVector = Icons.Default.ArrowDownward, contentDescription = "下移")
            }
            IconButton(
                onClick = onRemove,
                enabled = enabled
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "移除",
                    tint = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                )
            }
        }
    }
}
