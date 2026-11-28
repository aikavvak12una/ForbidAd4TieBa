package com.forbidad4tieba.hook.utils

import android.annotation.TargetApi
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

internal object ModuleDownloads {
    fun write(context: Context, fileName: String, mimeType: String, content: String): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            writeWithMediaStore(context, fileName, mimeType, content)
        } else {
            writeToLegacyDownloads(fileName, content)
            fileName
        }

    @TargetApi(Build.VERSION_CODES.Q)
    private fun writeWithMediaStore(context: Context, fileName: String, mimeType: String, content: String): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("downloads insert returned null")
        try {
            val stream = resolver.openOutputStream(uri, "w") ?: error("downloads output stream returned null")
            stream.writer(Charsets.UTF_8).use { it.write(content) }
            val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            check(resolver.update(uri, published, null, null) > 0) { "downloads publish failed" }
        } catch (failure: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw failure
        }
        return runCatching {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: fileName
    }

    @Suppress("DEPRECATION")
    private fun writeToLegacyDownloads(fileName: String, content: String) {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        check(downloads.isDirectory || downloads.mkdirs()) { "downloads directory unavailable" }
        File(downloads, fileName).writeText(content, Charsets.UTF_8)
    }
}
