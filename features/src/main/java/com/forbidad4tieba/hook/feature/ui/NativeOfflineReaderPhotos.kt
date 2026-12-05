package com.forbidad4tieba.hook.feature.ui

import android.animation.ObjectAnimator
import android.app.Activity
import android.content.ContentValues
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

/** Photo controls and explicit publication; the WebView owns image dragging and zooming. */
internal class NativeOfflineReaderPhotos(
    private val activity: Activity,
    private val web: WebView,
    private val container: FrameLayout,
    private val worker: ExecutorService,
    private val isActive: () -> Boolean,
    private val navigate: (String) -> Unit,
) {
    private val density = activity.resources.displayMetrics.density
    private var photo: NativeOfflineThreadExportArchive.ReaderPhoto? = null
    private var saving = false
    private var selectedAuthor = false
    private var selectionAnimation: ObjectAnimator? = null
    private val selected = View(web.context).apply {
        background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.WHITE) }
    }
    private val labels = listOf(Text.READER_PHOTOS_ALL, Text.PORTABLE_THREAD_AUTHOR).mapIndexed { index, label ->
        TextView(web.context).apply {
            text = label
            textSize = 12f
            includeFontPadding = false
            gravity = Gravity.CENTER
            isFocusable = true
            setOnClickListener {
                val current = photo ?: return@setOnClickListener
                if (!isActive() || current.onlyAuthor == (index == 1)) return@setOnClickListener
                val target = if (index == 0) current.all else current.author
                if (target == null) Toast.makeText(activity, Text.READER_PHOTOS_AUTHOR_EMPTY, Toast.LENGTH_SHORT).show()
                else navigate(target)
            }
        }
    }
    val scope = FrameLayout(web.context).apply {
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(Color.BLACK)
            setStroke((density * .6f).coerceAtLeast(1f).toInt(), 0xff7c7c83.toInt())
        }
        addView(selected, FrameLayout.LayoutParams(dp(40), dp(24)))
        addView(LinearLayout(context).apply {
            labels.forEach { addView(it, LinearLayout.LayoutParams(dp(40), dp(24))) }
        }, FrameLayout.LayoutParams(dp(80), dp(24)))
        visibility = View.GONE
    }
    private val save = FrameLayout(web.context).apply {
        contentDescription = Text.PORTABLE_SAVE_IMAGE
        isFocusable = true
        addView(object : View(context) {
            private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 1.5f * density
                strokeCap = Paint.Cap.ROUND
            }
            override fun onDraw(canvas: Canvas) {
                val x = width / 2f
                val y = height / 2f
                val unit = density * 8
                val radius = unit * 1.45f
                canvas.drawArc(RectF(x - radius, y - radius, x + radius, y + radius), -45f, 270f, false, pen)
                canvas.drawLine(x, y - unit * 1.3f, x, y + unit * .6f, pen)
                canvas.drawLine(x - unit * .6f, y, x, y + unit * .6f, pen)
                canvas.drawLine(x + unit * .6f, y, x, y + unit * .6f, pen)
            }
        }, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER))
        setOnClickListener { photo?.let { save(it.file) } }
        visibility = View.GONE
    }
    init {
        container.addView(save, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.BOTTOM).apply {
            rightMargin = dp(12)
            bottomMargin = dp(12)
        })
    }

    fun update(value: NativeOfflineThreadExportArchive.ReaderPhoto?) {
        photo = value
        scope.visibility = if (value == null) View.GONE else View.VISIBLE
        val author = value?.onlyAuthor == true
        if (author != selectedAuthor) {
            selectionAnimation?.cancel()
            selectionAnimation = ObjectAnimator.ofFloat(selected, View.TRANSLATION_X, if (author) dp(40).toFloat() else 0f).apply {
                duration = 160
                start()
            }
            selectedAuthor = author
        }
        labels.forEachIndexed { index, label ->
            label.isSelected = (index == 1) == author
            label.setTextColor(if (label.isSelected) 0xff272829.toInt() else 0xffb0b0ba.toInt())
        }
        save.visibility = if (value == null) View.GONE else View.VISIBLE
    }

    fun close() {
        selectionAnimation?.cancel()
        container.removeView(save)
        photo = null
    }

    private fun dp(value: Int) = (value * density + .5f).toInt()

    private fun save(file: File) {
        if (saving || !isActive()) return
        saving = true
        try {
            worker.execute {
                val saved = runCatching {
                    val extension = file.extension.lowercase()
                    val mime = when (extension) {
                        "jpg" -> "image/jpeg"
                        "png" -> "image/png"
                        "gif" -> "image/gif"
                        "webp" -> "image/webp"
                        else -> error("Unsupported saved image")
                    }
                    val resolver = activity.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, "tieba-${System.currentTimeMillis()}.$extension")
                        put(MediaStore.Images.Media.MIME_TYPE, mime)
                        if (Build.VERSION.SDK_INT >= 29) {
                            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Tieba")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                    }
                    val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                    try {
                        checkNotNull(resolver.openOutputStream(uri)).use { output -> file.inputStream().use { it.copyTo(output) } }
                        if (Build.VERSION.SDK_INT >= 29) resolver.update(uri,
                            ContentValues(1).apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                    } catch (failure: Exception) {
                        resolver.delete(uri, null, null)
                        throw failure
                    }
                }.isSuccess
                web.post {
                    saving = false
                    if (isActive()) Toast.makeText(activity, if (saved) Text.PORTABLE_IMAGE_SAVED else Text.PORTABLE_IMAGE_SAVE_FAILED, Toast.LENGTH_SHORT).show()
                }
            }
        } catch (_: RejectedExecutionException) {
            saving = false
        }
    }
}
