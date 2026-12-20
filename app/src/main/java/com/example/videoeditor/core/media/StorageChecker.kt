package com.example.videoeditor.core.media

import android.content.Context
import android.os.StatFs
import java.io.File

class InsufficientStorageException(
    val requiredBytes: Long,
    val availableBytes: Long
) : Exception("存储空间不足")

class StorageChecker(private val context: Context) {

    fun workRoot(): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "tasks").apply { mkdirs() }
    }

    fun taskDir(taskId: String): File {
        return File(workRoot(), taskId).apply { mkdirs() }
    }

    fun availableBytes(dir: File = workRoot()): Long {
        val target = if (dir.exists()) dir else dir.parentFile ?: dir
        return runCatching {
            if (!target.exists()) target.mkdirs()
            StatFs(target.absolutePath).availableBytes
        }.getOrDefault(0L)
    }

    fun requireSpace(requiredBytes: Long, dir: File = workRoot()) {
        if (requiredBytes <= 0L) return
        val available = availableBytes(dir)
        if (available < requiredBytes) {
            throw InsufficientStorageException(requiredBytes, available)
        }
    }

    fun cleanupStaleTaskDirs(maxAgeMs: Long = 24L * 60L * 60L * 1000L) {
        val now = System.currentTimeMillis()
        val root = workRoot()
        root.listFiles()?.forEach { child ->
            if (child.isDirectory &&
                (now - child.lastModified() > maxAgeMs || child.listFiles().isNullOrEmpty())
            ) {
                child.deleteRecursively()
            }
        }
    }
}
