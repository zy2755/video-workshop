package com.example.videoeditor.core.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

class MediaStoreExporter(private val context: Context) {

    data class SavedVideo(
        val uri: Uri,
        val displayName: String,
        val relativePath: String
    )

    suspend fun saveVideo(
        source: File,
        displayName: String,
        onProgress: (Float) -> Unit = {}
    ): SavedVideo = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_MOVIES}/视频工坊"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values)
            ?: throw IOException("无法在相册中创建视频文件")
        try {
            val total = source.length().coerceAtLeast(1L)
            var copied = 0L
            resolver.openOutputStream(uri, "w")?.use { output ->
                source.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                    }
                    output.flush()
                }
            } ?: throw IOException("无法写入相册文件")
            val done = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            resolver.update(uri, done, null, null)
            onProgress(1f)
            SavedVideo(uri = uri, displayName = displayName, relativePath = relativePath)
        } catch (error: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }

    suspend fun saveImages(
        files: List<File>,
        folderName: String,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): List<Uri> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_PICTURES}/视频工坊/$folderName"
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val created = mutableListOf<Uri>()
        try {
            files.forEachIndexed { index, file ->
                coroutineContext.ensureActive()
                val mimeType = if (file.extension.equals("png", ignoreCase = true)) {
                    "image/png"
                } else {
                    "image/jpeg"
                }
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(collection, values)
                    ?: throw IOException("无法在相册中创建图片：${file.name}")
                created.add(uri)
                resolver.openOutputStream(uri, "w")?.use { output ->
                    file.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                } ?: throw IOException("无法写入相册图片：${file.name}")
                val done = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                onProgress(index + 1, files.size)
            }
            created.toList()
        } catch (error: Throwable) {
            created.forEach { uri -> runCatching { resolver.delete(uri, null, null) } }
            throw error
        }
    }

    fun cleanupOrphanedPending() {
        cleanupPendingForCollection(
            collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            relativePrefix = "${Environment.DIRECTORY_MOVIES}/视频工坊%"
        )
        cleanupPendingForCollection(
            collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            relativePrefix = "${Environment.DIRECTORY_PICTURES}/视频工坊%"
        )
    }

    private fun cleanupPendingForCollection(collection: Uri, relativePrefix: String) {
        runCatching {
            val resolver = context.contentResolver
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.RELATIVE_PATH
            )
            val selection = "${MediaStore.MediaColumns.IS_PENDING}=1 AND " +
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            resolver.query(collection, projection, selection, arrayOf(relativePrefix), null)?.use { cursor ->
                val idIndex = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                if (idIndex < 0) return@use
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIndex)
                    val itemUri = android.content.ContentUris.withAppendedId(collection, id)
                    runCatching { resolver.delete(itemUri, null, null) }
                }
            }
        }
    }
}
