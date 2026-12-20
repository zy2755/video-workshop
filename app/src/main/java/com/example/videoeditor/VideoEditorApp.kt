package com.example.videoeditor

import android.app.Application
import com.example.videoeditor.core.task.ProcessingCoordinator
import com.example.videoeditor.core.task.TaskNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VideoEditorApp : Application() {

    lateinit var coordinator: ProcessingCoordinator
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        TaskNotification.createChannel(this)
        coordinator = ProcessingCoordinator(this)
        appScope.launch {
            coordinator.performStartupCleanup()
        }
    }
}
