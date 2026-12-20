package com.example.videoeditor.core.task

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.videoeditor.VideoEditorApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ProcessingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        TaskNotification.createChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val coordinator = (application as VideoEditorApp).coordinator
        if (intent?.action == ACTION_CANCEL) {
            coordinator.cancelActive()
            return START_NOT_STICKY
        }

        val requestedTaskId = intent?.getStringExtra(EXTRA_TASK_ID)
        val task = coordinator.activeTask.value?.let { current ->
            if (requestedTaskId == null || current.id == requestedTaskId) current else null
        }

        if (task == null) {
            startForegroundCompat(TaskNotification.buildPlaceholder(this))
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundCompat(TaskNotification.buildOngoing(this, task))
        val observedTaskId = task.id
        observeJob?.cancel()
        observeJob = serviceScope.launch {
            coordinator.activeTask.collect { current ->
                if (current == null || current.id != observedTaskId) {
                    ServiceCompat.stopForeground(this@ProcessingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    TaskNotification.notifyOngoing(this@ProcessingService, current)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            // AndroidX core 1.17 的 ServiceCompat 会把 mediaProcessing 类型位过滤掉，这里直接调用系统 API。
            startForeground(
                TaskNotification.ONGOING_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            )
        } else {
            ServiceCompat.startForeground(
                this,
                TaskNotification.ONGOING_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        }
    }

    override fun onDestroy() {
        observeJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.example.videoeditor.action.START_PROCESSING"
        const val ACTION_CANCEL = "com.example.videoeditor.action.CANCEL_PROCESSING"
        const val EXTRA_TASK_ID = "extra_task_id"

        fun start(context: Context, taskId: String) {
            val intent = Intent(context, ProcessingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TASK_ID, taskId)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
