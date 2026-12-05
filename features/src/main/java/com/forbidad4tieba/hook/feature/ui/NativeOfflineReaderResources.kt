package com.forbidad4tieba.hook.feature.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ContentBlock
import java.io.IOException
import java.util.Base64
import android.graphics.Bitmap
import android.graphics.Canvas
import com.forbidad4tieba.hook.symbol.model.TiebaForumLevelIcons
import java.io.ByteArrayOutputStream

/** Resolves the built-in Tieba faces retained by the portable archive. Used by the archive worker. */
internal class NativeOfflineArchiveEmoticons(private val loadPng: (String) -> ByteArray?) {
    private val resolved = HashMap<String, ContentBlock.Emoticon?>()

    fun resolve(name: String): ContentBlock.Emoticon? {
        if (!resourceName.matches(name)) return null
        if (!resolved.containsKey(name)) {
            resolved[name] = loadPng(name)?.takeIf { bytes ->
                bytes.size <= MAX_BYTES && NativeOfflineTrialImageFiles.detectExtension(bytes, bytes.size, bytes.size.toLong()) == "png"
            }?.let { ContentBlock.Emoticon(name, Base64.getEncoder().encodeToString(it)) }
        }
        return resolved[name]
    }

    companion object {
        private const val MAX_BYTES = 16 * 1024
        private val resourceName = Regex("image_emoticon[0-9]{0,3}")

        @SuppressLint("DiscouragedApi") // The portable content supplies the host resource name.
        fun forHost(context: Context): NativeOfflineArchiveEmoticons = NativeOfflineArchiveEmoticons { name ->
            val resources = context.resources
            val id = resources.getIdentifier(name, "drawable", context.packageName)
            if (id == 0) return@NativeOfflineArchiveEmoticons null
            try {
                resources.openRawResource(id).use { input ->
                    val bytes = ByteArray(MAX_BYTES + 1)
                    var count = 0
                    while (count < bytes.size) {
                        val read = input.read(bytes, count, bytes.size - count)
                        if (read == -1) break
                        count += read
                    }
                    if (count <= MAX_BYTES) bytes.copyOf(count) else null
                }
            } catch (_: Resources.NotFoundException) {
                null
            } catch (_: IOException) {
                null
            }
        }
    }
}

/** Encodes each visible level once, on the reader's worker. */
internal class NativeOfflineForumLevelIcons(private val context: Context) {
    private val icons = HashMap<Int, String?>()

    fun resolve(level: Int): String? {
        if (!icons.containsKey(level)) icons[level] = encode(level)
        return icons[level]
    }

    private fun encode(level: Int): String? {
        val drawable = TiebaForumLevelIcons.resolve(context, level)?.mutate() ?: return null
        val width = drawable.intrinsicWidth
        val height = drawable.intrinsicHeight
        if (width <= 0 || height <= 0) return null
        val scale = minOf(1f, 128f / maxOf(width, height))
        val bitmap = Bitmap.createBitmap((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
            drawable.draw(Canvas(bitmap))
            val buffer = ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, buffer)) return null
            return Base64.getEncoder().encodeToString(buffer.toByteArray())
        } finally {
            bitmap.recycle()
        }
    }
}
