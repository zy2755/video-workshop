package com.example.videoeditor.core.task

import android.content.Context
import android.net.Uri
import android.util.Log
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.Statistics
import com.example.videoeditor.core.ffmpeg.CommandBuilder
import com.example.videoeditor.core.ffmpeg.FfmpegCommandException
import com.example.videoeditor.core.ffmpeg.FfmpegErrorMapper
import com.example.videoeditor.core.ffmpeg.FfmpegResult
import com.example.videoeditor.core.ffmpeg.FfmpegRunner
import com.example.videoeditor.core.ffmpeg.MergeProfile
import com.example.videoeditor.core.ffmpeg.ProgressMath
import com.example.videoeditor.core.ffmpeg.ProgressTracker
import com.example.videoeditor.core.ffmpeg.UserFacingError
import com.example.videoeditor.core.media.InsufficientStorageException
import com.example.videoeditor.core.media.MediaProbe
import com.example.videoeditor.core.media.MediaProbeException
import com.example.videoeditor.core.media.MediaStoreExporter
import com.example.videoeditor.core.media.StorageChecker
import com.example.videoeditor.core.model.ExportResolution
import com.example.videoeditor.core.model.ExtractMode
import com.example.videoeditor.core.model.MediaInfo
import com.example.videoeditor.core.model.ProcessingTask
import com.example.videoeditor.core.model.TaskPhase
import com.example.videoeditor.core.model.TaskProgress
import com.example.videoeditor.core.model.TaskRequest
import com.example.videoeditor.core.model.TaskType
import com.example.videoeditor.core.util.VideoMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

sealed interface StartResult {
    data class Started(val taskId: String) : StartResult
    data object Busy : StartResult
    data class Invalid(val message: String) : StartResult
}

class ProcessingCoordinator(private val context: Context) {

    private val probe = MediaProbe(context)
    private val storage = StorageChecker(context)
    private val exporter = MediaStoreExporter(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _activeTask = MutableStateFlow<ProcessingTask?>(null)
    val activeTask: StateFlow<ProcessingTask?> = _activeTask.asStateFlow()

    private val _latestTasks = MutableStateFlow<Map<TaskType, ProcessingTask>>(emptyMap())
    val latestTasks: StateFlow<Map<TaskType, ProcessingTask>> = _latestTasks.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var activeRunner: FfmpegRunner? = null

    private val cancelRequested = AtomicBoolean(false)
    private val ffmpegRunning = AtomicBoolean(false)
    private val progressLock = Any()
    private var lastProgressEmitMs = 0L
    private var lastProgressValue = -1f

    fun startTask(request: TaskRequest): StartResult {
        if (_activeTask.value != null) {
            return StartResult.Busy
        }
        val validation = validateRequest(request)
        if (validation != null) {
            return StartResult.Invalid(validation)
        }

        if (request.type == TaskType.REVERSE_PREVIEW || request.type == TaskType.MERGE_PREVIEW) {
            _latestTasks.value[request.type]?.let { previous ->
                cleanupTaskDir(previous.id)
            }
        }

        val task = ProcessingTask(
            id = UUID.randomUUID().toString(),
            type = request.type,
            request = request
        )
        synchronized(progressLock) {
            lastProgressEmitMs = 0L
            lastProgressValue = -1f
        }
        cancelRequested.set(false)
        ffmpegRunning.set(false)

        _activeTask.value = task
        _latestTasks.update { it + (task.type to task) }

        activeJob = scope.launch {
            executeTask(task.id)
        }
        runCatching {
            ProcessingService.start(context, task.id)
        }.onFailure { error ->
            Log.w(TAG, "无法启动前台服务，任务仍将在应用进程内执行", error)
        }
        return StartResult.Started(task.id)
    }

    fun retry(type: TaskType): StartResult {
        val latest = _latestTasks.value[type]
            ?: return StartResult.Invalid("没有可重试的任务")
        return startTask(latest.request)
    }

    fun cancelActive() {
        val task = _activeTask.value ?: return
        if (!task.progress.isActive) return
        cancelRequested.set(true)
        activeRunner?.cancel()
        if (!ffmpegRunning.get()) {
            activeJob?.cancel()
        }
    }

    fun clearTask(type: TaskType) {
        val active = _activeTask.value
        if (active != null && active.type == type) return
        val latest = _latestTasks.value[type] ?: return
        cleanupTaskDir(latest.id)
        _latestTasks.update { it - type }
    }

    fun performStartupCleanup() {
        // 进程重启后内存中的任务记录已失效，上次遗留的临时任务目录（包括预览文件）都可安全清理。
        runCatching { storage.cleanupStaleTaskDirs(0L) }
        runCatching { exporter.cleanupOrphanedPending() }
    }

    suspend fun probeUri(uri: Uri): MediaInfo = probe.probe(uri)

    fun availableStorageBytes(): Long = storage.availableBytes()

    private fun validateRequest(request: TaskRequest): String? {
        return when (request) {
            is TaskRequest.Merge -> {
                if (request.uris.size < 2) "至少选择 2 个视频" else null
            }

            is TaskRequest.MergePreview -> {
                if (request.uris.size < 2) "至少选择 2 个视频" else null
            }

            is TaskRequest.Extract -> {
                if (request.mode == ExtractMode.INTERVAL &&
                    (!request.intervalSec.isFinite() || request.intervalSec <= 0.0)
                ) {
                    "提取间隔必须大于 0"
                } else {
                    null
                }
            }

            else -> null
        }
    }

    private suspend fun executeTask(taskId: String) {
        val task = _activeTask.value?.takeIf { it.id == taskId } ?: return
        val taskDir = storage.taskDir(taskId)
        val runner = FfmpegRunner()
        activeRunner = runner
        var keepTaskDir = false

        try {
            val result = when (val request = task.request) {
                is TaskRequest.ReversePreview -> runReverse(
                    task = task,
                    uri = request.uri,
                    resolution = null,
                    isPreview = true,
                    runner = runner,
                    taskDir = taskDir
                )

                is TaskRequest.ReverseExport -> runReverse(
                    task = task,
                    uri = request.uri,
                    resolution = request.resolution,
                    isPreview = false,
                    runner = runner,
                    taskDir = taskDir
                )

                is TaskRequest.MergePreview -> runMerge(
                    task = task,
                    uris = request.uris,
                    isPreview = true,
                    runner = runner,
                    taskDir = taskDir
                )

                is TaskRequest.Merge -> runMerge(
                    task = task,
                    uris = request.uris,
                    isPreview = false,
                    runner = runner,
                    taskDir = taskDir
                )

                is TaskRequest.Extract -> runExtract(
                    task = task,
                    request = request,
                    runner = runner,
                    taskDir = taskDir
                )
            }
            keepTaskDir = result.keepTaskDir
            val finished = task.copy(
                progress = TaskProgress(
                    phase = TaskPhase.SUCCESS,
                    stageLabel = "完成",
                    progress = 1f
                ),
                outputUri = result.outputUri,
                outputLabel = result.outputLabel,
                imageCount = result.imageCount,
                errorMessage = null,
                errorDetail = null,
                canRetry = false
            )
            publish(finished)
            TaskNotification.notifyCompleted(context, finished)
        } catch (cancel: CancellationException) {
            val cancelled = task.copy(
                progress = TaskProgress(
                    phase = TaskPhase.CANCELLED,
                    stageLabel = "已取消",
                    progress = 0f
                ),
                errorMessage = null,
                errorDetail = null,
                canRetry = true
            )
            publish(cancelled)
            TaskNotification.cancelOngoing(context)
        } catch (error: Throwable) {
            val mapped = mapError(error)
            val failed = task.copy(
                progress = TaskProgress(
                    phase = TaskPhase.FAILED,
                    stageLabel = "处理失败",
                    progress = 0f
                ),
                errorMessage = mapped.message,
                errorDetail = mapped.detail,
                canRetry = mapped.canRetry
            )
            publish(failed)
            TaskNotification.cancelOngoing(context)
            TaskNotification.notifyFailed(context, failed)
            Log.w(TAG, "任务失败 type=${task.type} message=${mapped.message}", error)
        } finally {
            if (!keepTaskDir) {
                runCatching { taskDir.deleteRecursively() }
            }
            activeRunner = null
            activeJob = null
            ffmpegRunning.set(false)
            cancelRequested.set(false)
            _activeTask.update { current -> if (current?.id == taskId) null else current }
        }
    }

    private suspend fun runReverse(
        task: ProcessingTask,
        uri: Uri,
        resolution: ExportResolution?,
        isPreview: Boolean,
        runner: FfmpegRunner,
        taskDir: File
    ): TaskResult {
        publishProgress(
            task.id,
            TaskPhase.PREPARING,
            "正在读取视频信息",
            0.02f,
            force = true
        )
        val info = probeMedia(uri)
        checkActive()

        val plan = CommandBuilder.buildReversePlan(
            sourceWidth = info.width,
            sourceHeight = info.height,
            durationMs = info.durationMs,
            sourceFps = info.fps,
            resolution = resolution,
            isPreview = isPreview
        )
        if (plan.chunks.isEmpty() || plan.totalDurationSec <= 0.0) {
            throw MediaProbeException("视频时长无效，无法处理")
        }

        val estimatedBytes = CommandBuilder.mergeEstimatedBytes(
            plan.totalDurationSec,
            MergeProfile(
                width = plan.width,
                height = plan.height,
                fps = plan.fps,
                hasAudio = info.hasAudio
            )
        )
        val requiredBytes = if (isPreview) {
            max(200L * 1024 * 1024, estimatedBytes * 2 + 150L * 1024 * 1024)
        } else {
            max(300L * 1024 * 1024, estimatedBytes * 2 + 150L * 1024 * 1024)
        }
        storage.requireSpace(requiredBytes, taskDir)

        val chunkDir = File(taskDir, "chunks").apply { mkdirs() }
        val outputFile = File(
            taskDir,
            if (isPreview) "reverse_preview.mp4" else "reverse_result.mp4"
        )
        val total = plan.totalDurationSec
        val crf = if (isPreview) CommandBuilder.PREVIEW_CRF else CommandBuilder.EXPORT_CRF
        val audioKbps = if (isPreview) {
            CommandBuilder.PREVIEW_AUDIO_KBPS
        } else {
            CommandBuilder.EXPORT_AUDIO_KBPS
        }

        var completedSec = 0.0
        plan.chunks.forEachIndexed { index, chunk ->
            checkActive()
            val chunkPath = File(
                chunkDir,
                String.format(Locale.US, "chunk_%06d.mp4", index)
            ).absolutePath
            // 每次 FFmpeg 会话都会关闭输入 fd，分块处理需要为每段重新获取 SAF 参数。
            val safParameter = safParameter(uri)
            val command = CommandBuilder.reverseChunkCommand(
                inputArg = safParameter,
                outputPath = chunkPath,
                plan = plan,
                chunkIndex = index,
                hasAudio = info.hasAudio,
                crf = crf,
                audioBitrateKbps = audioKbps
            )
            val label = "正在倒放 ${index + 1}/${plan.chunks.size} 段"
            publishProgress(
                task.id,
                TaskPhase.PROCESSING,
                label,
                ProgressMath.overall(
                    completedWeight = completedSec * 0.90,
                    currentWeight = chunk.durationSec * 0.90,
                    currentFraction = 0.0,
                    totalWeight = total
                ),
                force = true
            )
            val result = runFfmpeg(runner, command) { stats ->
                val statSec = (stats.time / 1000.0).coerceIn(0.0, chunk.durationSec)
                val fraction = if (chunk.durationSec > 0.0) statSec / chunk.durationSec else 0.0
                publishProgress(
                    task.id,
                    TaskPhase.PROCESSING,
                    label,
                    ProgressMath.overall(
                        completedWeight = completedSec * 0.90,
                        currentWeight = chunk.durationSec * 0.90,
                        currentFraction = fraction,
                        totalWeight = total
                    )
                )
            }
            if (cancelRequested.get() || result.cancelled) {
                throw CancellationException("cancelled")
            }
            if (!result.success) {
                throw FfmpegCommandException(result.output)
            }
            completedSec += chunk.durationSec
        }

        checkActive()
        val orderedPaths = CommandBuilder.reverseChunkIndices(plan).map { index ->
            File(chunkDir, String.format(Locale.US, "chunk_%06d.mp4", index)).absolutePath
        }
        val listFile = File(taskDir, "concat.txt")
        listFile.writeText(CommandBuilder.concatFileContent(orderedPaths))
        val concatLabel = "正在拼接倒放视频"
        publishProgress(
            task.id,
            TaskPhase.PROCESSING,
            concatLabel,
            ProgressMath.overall(total * 0.90, total * 0.05, 0.1, total),
            force = true
        )
        val concatResult = runFfmpeg(
            runner,
            CommandBuilder.concatCommand(listFile.absolutePath, outputFile.absolutePath)
        ) { stats ->
            val fraction = if (total > 0.0) {
                (stats.time / 1000.0 / total).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
            publishProgress(
                task.id,
                TaskPhase.PROCESSING,
                concatLabel,
                ProgressMath.overall(total * 0.90, total * 0.05, fraction, total)
            )
        }
        if (cancelRequested.get() || concatResult.cancelled) {
            throw CancellationException("cancelled")
        }
        if (!concatResult.success) {
            throw FfmpegCommandException(concatResult.output)
        }

        checkActive()
        publishProgress(
            task.id,
            TaskPhase.PROCESSING,
            "正在校验结果",
            0.96f,
            force = true
        )
        val outputInfo = try {
            probe.probeFile(outputFile)
        } catch (error: Throwable) {
            throw ProcessingException("倒放结果校验失败，请重试", detail = error.message)
        }
        if (abs(outputInfo.durationMs - info.durationMs) > 1000L) {
            throw ProcessingException("倒放结果时长异常，请重试")
        }

        if (isPreview) {
            publishProgress(
                task.id,
                TaskPhase.PROCESSING,
                "预览已生成",
                1f,
                force = true
            )
            return TaskResult(
                outputUri = Uri.fromFile(outputFile),
                outputLabel = "倒放预览已生成",
                keepTaskDir = true
            )
        }

        checkActive()
        publishProgress(
            task.id,
            TaskPhase.SAVING,
            "正在保存到相册",
            0.96f,
            force = true
        )
        val fileName = "倒放_${VideoMath.baseName(info.displayName)}_${VideoMath.timestamp()}.mp4"
        val saved = exporter.saveVideo(outputFile, fileName) { fraction ->
            publishProgress(
                task.id,
                TaskPhase.SAVING,
                "正在保存到相册",
                0.96f + 0.04f * fraction
            )
        }
        return TaskResult(
            outputUri = saved.uri,
            outputLabel = "已保存到 相册/Movies/视频工坊",
            keepTaskDir = false
        )
    }

    private suspend fun runMerge(
        task: ProcessingTask,
        uris: List<Uri>,
        isPreview: Boolean,
        runner: FfmpegRunner,
        taskDir: File
    ): TaskResult {
        if (uris.size < 2) {
            throw ProcessingException("至少选择 2 个视频", canRetry = false)
        }
        publishProgress(
            task.id,
            TaskPhase.PREPARING,
            "正在读取视频信息",
            0.02f,
            force = true
        )
        val infos = uris.map { uri ->
            checkActive()
            probeMedia(uri)
        }
        checkActive()

        val first = infos.first()
        val profile = CommandBuilder.buildMergeProfile(
            firstWidth = first.width,
            firstHeight = first.height,
            firstFps = first.fps,
            anyAudio = infos.any { it.hasAudio },
            isPreview = isPreview
        )
        val totalSec = infos.sumOf { it.durationSec }
        if (totalSec <= 0.0) {
            throw ProcessingException("视频时长无效，无法处理", canRetry = false)
        }
        val estimatedBytes = CommandBuilder.mergeEstimatedBytes(totalSec, profile)
        val requiredBytes = if (isPreview) {
            max(200L * 1024 * 1024, estimatedBytes * 2 + 150L * 1024 * 1024)
        } else {
            (estimatedBytes.toDouble() * 2.2 + 200.0 * 1024 * 1024).toLong()
        }
        storage.requireSpace(requiredBytes, taskDir)
        val crf = if (isPreview) CommandBuilder.PREVIEW_CRF else CommandBuilder.MERGE_CRF
        val audioKbps = if (isPreview) {
            CommandBuilder.PREVIEW_AUDIO_KBPS
        } else {
            CommandBuilder.MERGE_AUDIO_KBPS
        }

        val normDir = File(taskDir, "norm").apply { mkdirs() }
        var completedSec = 0.0
        infos.forEachIndexed { index, info ->
            checkActive()
            val normalizedPath = File(
                normDir,
                String.format(Locale.US, "norm_%04d.mp4", index)
            ).absolutePath
            val command = CommandBuilder.mergeNormalizeCommand(
                inputArg = safParameter(uris[index]),
                outputPath = normalizedPath,
                clipDurationSec = info.durationSec,
                profile = profile,
                clipHasAudio = info.hasAudio,
                crf = crf,
                audioBitrateKbps = audioKbps
            )
            val label = "正在处理片段 ${index + 1}/${infos.size}"
            publishProgress(
                task.id,
                TaskPhase.PROCESSING,
                label,
                ProgressMath.overall(
                    completedWeight = completedSec * 0.90,
                    currentWeight = info.durationSec * 0.90,
                    currentFraction = 0.0,
                    totalWeight = totalSec
                ),
                force = true
            )
            val result = runFfmpeg(runner, command) { stats ->
                val statSec = (stats.time / 1000.0).coerceIn(0.0, info.durationSec)
                val fraction = if (info.durationSec > 0.0) statSec / info.durationSec else 0.0
                publishProgress(
                    task.id,
                    TaskPhase.PROCESSING,
                    label,
                    ProgressMath.overall(
                        completedWeight = completedSec * 0.90,
                        currentWeight = info.durationSec * 0.90,
                        currentFraction = fraction,
                        totalWeight = totalSec
                    )
                )
            }
            if (cancelRequested.get() || result.cancelled) {
                throw CancellationException("cancelled")
            }
            if (!result.success) {
                throw FfmpegCommandException(result.output)
            }
            completedSec += info.durationSec
        }

        checkActive()
        val normalizedPaths = infos.indices.map { index ->
            File(normDir, String.format(Locale.US, "norm_%04d.mp4", index)).absolutePath
        }
        val listFile = File(taskDir, "concat.txt")
        listFile.writeText(CommandBuilder.concatFileContent(normalizedPaths))
        val outputFile = File(
            taskDir,
            if (isPreview) "merge_preview.mp4" else "merge_result.mp4"
        )
        val concatLabel = "正在拼接视频"
        publishProgress(
            task.id,
            TaskPhase.PROCESSING,
            concatLabel,
            ProgressMath.overall(totalSec * 0.90, totalSec * 0.05, 0.1, totalSec),
            force = true
        )
        val concatResult = runFfmpeg(
            runner,
            CommandBuilder.concatCommand(listFile.absolutePath, outputFile.absolutePath)
        ) { stats ->
            val fraction = if (totalSec > 0.0) {
                (stats.time / 1000.0 / totalSec).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
            publishProgress(
                task.id,
                TaskPhase.PROCESSING,
                concatLabel,
                ProgressMath.overall(totalSec * 0.90, totalSec * 0.05, fraction, totalSec)
            )
        }
        if (cancelRequested.get() || concatResult.cancelled) {
            throw CancellationException("cancelled")
        }
        if (!concatResult.success) {
            throw FfmpegCommandException(concatResult.output)
        }

        checkActive()
        publishProgress(
            task.id,
            TaskPhase.PROCESSING,
            "正在校验结果",
            0.96f,
            force = true
        )
        val outputInfo = try {
            probe.probeFile(outputFile)
        } catch (error: Throwable) {
            throw ProcessingException("合并结果校验失败，请重试", detail = error.message)
        }
        val expectedMs = infos.sumOf { it.durationMs }
        val tolerance = max(1500L, (expectedMs * 0.01).toLong())
        if (abs(outputInfo.durationMs - expectedMs) > tolerance) {
            throw ProcessingException("合并结果时长异常，请重试")
        }
        if (profile.hasAudio && !outputInfo.hasAudio) {
            throw ProcessingException("合并结果缺少音频，请重试")
        }

        if (isPreview) {
            publishProgress(
                task.id,
                TaskPhase.PROCESSING,
                "预览已生成",
                1f,
                force = true
            )
            return TaskResult(
                outputUri = Uri.fromFile(outputFile),
                outputLabel = "预览已生成，确认效果后导出正式视频",
                keepTaskDir = true
            )
        }

        checkActive()
        publishProgress(
            task.id,
            TaskPhase.SAVING,
            "正在保存到相册",
            0.96f,
            force = true
        )
        val fileName = "合并_${VideoMath.timestamp()}.mp4"
        val saved = exporter.saveVideo(outputFile, fileName) { fraction ->
            publishProgress(
                task.id,
                TaskPhase.SAVING,
                "正在保存到相册",
                0.96f + 0.04f * fraction
            )
        }
        return TaskResult(
            outputUri = saved.uri,
            outputLabel = "已保存到 相册/Movies/视频工坊",
            keepTaskDir = false
        )
    }

    private suspend fun runExtract(
        task: ProcessingTask,
        request: TaskRequest.Extract,
        runner: FfmpegRunner,
        taskDir: File
    ): TaskResult {
        if (request.mode == ExtractMode.INTERVAL &&
            (!request.intervalSec.isFinite() || request.intervalSec <= 0.0)
        ) {
            throw ProcessingException("提取间隔必须大于 0", canRetry = false)
        }
        publishProgress(
            task.id,
            TaskPhase.PREPARING,
            "正在读取视频信息",
            0.02f,
            force = true
        )
        val info = probeMedia(request.uri)
        checkActive()

        val estimatedFrames = VideoMath.estimateFrameCount(
            durationMs = info.durationMs,
            mode = request.mode,
            intervalSec = request.intervalSec,
            fps = info.fps
        )
        if (estimatedFrames <= 0) {
            throw MediaProbeException("视频时长无效，无法处理")
        }
        val perImageBytes = VideoMath.estimateImageBytes(info.width, info.height, request.format)
        val requiredBytes = VideoMath.estimateExtractRequiredBytes(estimatedFrames, perImageBytes)
        storage.requireSpace(requiredBytes, taskDir)

        val framesDir = File(taskDir, "frames").apply { mkdirs() }
        val pattern = File(
            framesDir,
            "frame_%06d.${request.format.extension}"
        ).absolutePath
        val safParameter = safParameter(request.uri)
        val command = CommandBuilder.extractCommand(
            inputArg = safParameter,
            outputPattern = pattern,
            mode = request.mode,
            intervalSec = request.intervalSec,
            format = request.format
        )

        val label = "正在提取画面"
        publishProgress(
            task.id,
            TaskPhase.PROCESSING,
            label,
            0.03f,
            detail = "已提取 0 / 约 $estimatedFrames 张",
            force = true
        )
        val result = runFfmpeg(runner, command) { stats ->
            val frameFromStats = stats.videoFrameNumber.coerceAtLeast(0)
            val framesPerSecond = when (request.mode) {
                ExtractMode.INTERVAL -> if (request.intervalSec > 0.0) 1.0 / request.intervalSec else 1.0
                ExtractMode.EVERY_FRAME -> info.fps.coerceAtLeast(1.0)
            }
            val frameFromTime = ((stats.time / 1000.0) * framesPerSecond).toInt().coerceAtLeast(0)
            val done = max(frameFromStats, frameFromTime)
            val fraction = (done.toDouble() / estimatedFrames.toDouble()).coerceIn(0.0, 1.0)
            publishProgress(
                task.id,
                TaskPhase.PROCESSING,
                label,
                0.03f + 0.80f * fraction.toFloat(),
                detail = "已提取 $done / 约 $estimatedFrames 张"
            )
        }
        if (cancelRequested.get() || result.cancelled) {
            throw CancellationException("cancelled")
        }
        if (!result.success) {
            throw FfmpegCommandException(result.output)
        }

        checkActive()
        val files = framesDir.listFiles()
            ?.filter { file ->
                file.isFile && file.extension.equals(request.format.extension, ignoreCase = true)
            }
            ?.sortedBy { it.name }
            .orEmpty()
        if (files.isEmpty()) {
            throw ProcessingException("未能提取到任何画面，请更换视频或调整间隔后重试")
        }

        val folderName = "${VideoMath.baseName(info.displayName)}_${VideoMath.timestamp()}"
        publishProgress(
            task.id,
            TaskPhase.SAVING,
            "正在保存到相册",
            0.85f,
            detail = "正在保存 0 / ${files.size}",
            force = true
        )
        val uris = exporter.saveImages(files, folderName) { saved, total ->
            publishProgress(
                task.id,
                TaskPhase.SAVING,
                "正在保存到相册",
                0.85f + 0.15f * (saved.toFloat() / total.toFloat()),
                detail = "正在保存 $saved / $total"
            )
        }
        return TaskResult(
            outputUri = uris.firstOrNull(),
            outputLabel = "已保存 ${uris.size} 张到 相册/Pictures/视频工坊/$folderName",
            imageCount = uris.size,
            keepTaskDir = false
        )
    }

    private suspend fun runFfmpeg(
        runner: FfmpegRunner,
        command: String,
        onStatistics: (Statistics) -> Unit
    ): FfmpegResult {
        ffmpegRunning.set(true)
        return try {
            runner.run(command, onStatistics)
        } finally {
            ffmpegRunning.set(false)
        }
    }

    private suspend fun checkActive() {
        currentCoroutineContext().ensureActive()
        if (cancelRequested.get()) {
            throw CancellationException("cancelled")
        }
    }

    private suspend fun probeMedia(uri: Uri): MediaInfo {
        return try {
            probe.probe(uri)
        } catch (error: CancellationException) {
            throw error
        } catch (error: MediaProbeException) {
            throw error
        } catch (error: Throwable) {
            throw MediaProbeException("无法读取该视频，请重新选择文件", error.message)
        }
    }

    private fun safParameter(uri: Uri): String {
        return try {
            FFmpegKitConfig.getSafParameterForRead(context, uri)
        } catch (error: Throwable) {
            throw MediaProbeException("无法读取该视频，请重新选择文件", error.message)
        }
    }

    private fun publishProgress(
        taskId: String,
        phase: TaskPhase,
        stageLabel: String,
        progress: Float,
        detail: String? = null,
        force: Boolean = false
    ) {
        val clamped = progress.coerceIn(0f, 1f)
        val now = System.currentTimeMillis()
        synchronized(progressLock) {
            if (!force && now - lastProgressEmitMs < PROGRESS_THROTTLE_MS &&
                abs(clamped - lastProgressValue) < 0.01f
            ) {
                return
            }
            lastProgressEmitMs = now
            lastProgressValue = clamped
        }
        val current = _activeTask.value
        if (current?.id != taskId) return
        publish(
            current.copy(
                progress = TaskProgress(
                    phase = phase,
                    stageLabel = stageLabel,
                    progress = clamped,
                    detail = detail
                )
            )
        )
    }

    private fun publish(task: ProcessingTask) {
        if (_activeTask.value?.id == task.id) {
            _activeTask.value = task
        }
        _latestTasks.update { current ->
            if (current[task.type]?.id == task.id) {
                current + (task.type to task)
            } else {
                current
            }
        }
    }

    private fun mapError(error: Throwable): UserFacingError {
        return when (error) {
            is InsufficientStorageException -> UserFacingError(
                message = "存储空间不足，请清理后重试",
                detail = "需要 ${VideoMath.formatBytes(error.requiredBytes)}，" +
                    "当前可用 ${VideoMath.formatBytes(error.availableBytes)}",
                canRetry = true
            )

            is MediaProbeException -> UserFacingError(
                message = error.message ?: "无法读取该视频",
                detail = error.detail,
                canRetry = false
            )

            is ProcessingException -> UserFacingError(
                message = error.message ?: "处理失败，请重试",
                detail = error.detail,
                canRetry = error.canRetry
            )

            is FfmpegCommandException -> FfmpegErrorMapper.map(error.output)

            is IOException -> UserFacingError(
                message = "保存到相册失败，请检查存储空间后重试",
                detail = error.message,
                canRetry = true
            )

            else -> FfmpegErrorMapper.map(error.message, cancelled = cancelRequested.get())
        }
    }

    private fun cleanupTaskDir(taskId: String) {
        runCatching {
            val dir = File(storage.workRoot(), taskId)
            if (dir.exists()) dir.deleteRecursively()
        }
    }

    private data class TaskResult(
        val outputUri: Uri?,
        val outputLabel: String,
        val imageCount: Int? = null,
        val keepTaskDir: Boolean = false
    )

    private class ProcessingException(
        message: String,
        val canRetry: Boolean = true,
        val detail: String? = null
    ) : Exception(message)

    companion object {
        private const val TAG = "ProcessingCoordinator"
        private const val PROGRESS_THROTTLE_MS = 150L
    }
}
