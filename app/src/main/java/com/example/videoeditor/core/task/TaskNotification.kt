package com.example.videoeditor.core.task

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.videoeditor.MainActivity
import com.example.videoeditor.R
import com.example.videoeditor.core.model.ProcessingTask
import kotlin.math.roundToInt

object TaskNotification {

    const val CHANNEL_ID = "video_processing"
    const val ONGOING_ID = 1001
    private const val RESULT_ID = 1002
    private const val FAILURE_ID = 1003

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "视频处理",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "视频倒放、合并与提取帧的任务进度"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun buildOngoing(context: Context, task: ProcessingTask): Notification {
        val percent = (task.progress.progress * 100f).roundToInt().coerceIn(0, 100)
        val text = buildString {
            append(task.progress.stageLabel)
            append(" · ")
            append(percent)
            append('%')
            task.progress.detail?.takeIf { it.isNotBlank() }?.let {
                append(" · ")
                append(it)
            }
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_video)
            .setContentTitle("视频工坊 · ${task.type.label}")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentIntent(context))
            .addAction(0, "取消", cancelIntent(context))
            .build()
    }

    fun buildPlaceholder(context: Context): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_video)
            .setContentTitle("视频工坊")
            .setContentText("准备处理任务")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(contentIntent(context))
            .build()
    }

    @SuppressLint("MissingPermission")
    fun notifyOngoing(context: Context, task: ProcessingTask) {
        if (!canNotify(context)) return
        runCatching {
            NotificationManagerCompat.from(context).notify(ONGOING_ID, buildOngoing(context, task))
        }
    }

    fun cancelOngoing(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(ONGOING_ID)
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyCompleted(context: Context, task: ProcessingTask) {
        if (!canNotify(context)) return
        val text = task.outputLabel ?: "处理完成"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_video)
            .setContentTitle("${task.type.label}完成")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(RESULT_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    fun notifyFailed(context: Context, task: ProcessingTask) {
        if (!canNotify(context)) return
        val text = task.errorMessage ?: "处理失败，请重试"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_video)
            .setContentTitle("${task.type.label}失败")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(contentIntent(context))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(FAILURE_ID, notification)
        }
    }

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun contentIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelIntent(context: Context): PendingIntent {
        val intent = Intent(context, ProcessingService::class.java).apply {
            action = ProcessingService.ACTION_CANCEL
        }
        return PendingIntent.getService(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
