package com.forbidad4tieba.hook.feature.ui

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.forbidad4tieba.hook.ui.UiText
import java.util.concurrent.ExecutorService

/** One transient reply surface. Closing it releases its WebView and leaves the post untouched. */
internal class NativeOfflineReaderSubfloors(
    activity: Activity,
    private val container: FrameLayout,
    private val document: NativeOfflineThreadExportArchive.ReaderDocument,
    worker: ExecutorService,
    private val night: Boolean,
    isActive: () -> Boolean,
    configure: (WebView, () -> Boolean) -> Unit,
    private val onClosed: () -> Unit,
) {
    private val context = container.context
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density + .5f).toInt()
    @Volatile private var open = true
    private val overlay = FrameLayout(context).apply { setBackgroundColor(0x66000000) }
    val web = WebView(context)
    private var replyScreen = false
    private val drag = NativeOfflineSubfloorDrag(ViewConfiguration.get(context).scaledTouchSlop.toFloat(), dp(80).toFloat())
    private val slot: FrameLayout = object : FrameLayout(context) {
        private var ownsDrag = false
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                ownsDrag = false
                drag.begin(event.rawX, event.rawY)
            }
            if (!replyScreen || event.pointerCount != 1) {
                drag.cancel()
                if (!ownsDrag) return super.dispatchTouchEvent(event)
                sheet.animate().translationY(0f).setDuration(160).start()
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (drag.move(event.rawX, event.rawY, !web.canScrollVertically(-1))) {
                    if (!ownsDrag) {
                        val cancel = MotionEvent.obtain(event)
                        try {
                            cancel.action = MotionEvent.ACTION_CANCEL
                            super.dispatchTouchEvent(cancel)
                        } finally { cancel.recycle() }
                        ownsDrag = true
                        sheet.animate().cancel()
                    }
                    sheet.translationY = drag.distance
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!ownsDrag) { drag.cancel(); return super.dispatchTouchEvent(event) }
                    val close = if (event.actionMasked == MotionEvent.ACTION_UP) drag.end() else {
                        drag.cancel(); false
                    }
                    ownsDrag = false
                    if (close) dismiss() else sheet.animate().translationY(0f).setDuration(160).start()
                    return true
                }
            }
            return if (ownsDrag) true else super.dispatchTouchEvent(event)
        }
    }.apply { addView(web, FrameLayout.LayoutParams(-1, -1)) }
    private val title = TextView(context).apply {
        textSize = 16f
        includeFontPadding = false
        gravity = Gravity.CENTER
        isSingleLine = true
    }
    private val close = NativeOfflineReaderNavigationIcon(context, cross = true).apply {
        contentDescription = UiText.NativeOfflineTrial.READER_CLOSE
        isFocusable = true
        setOnClickListener { back() }
    }
    // The header background only handles drags. Child controls own clicks and accessibility actions.
    private val header = object : FrameLayout(context) {
        private val headerDrag = NativeOfflineSubfloorDrag(
            ViewConfiguration.get(context).scaledTouchSlop.toFloat(), dp(80).toFloat(),
        )
        private var childOwnsTouch = false

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                childOwnsTouch = super.dispatchTouchEvent(event)
                if (!childOwnsTouch) headerDrag.begin(event.rawX, event.rawY)
                return true
            }
            if (childOwnsTouch) return super.dispatchTouchEvent(event)
            when {
                event.pointerCount > 1 || event.actionMasked == MotionEvent.ACTION_CANCEL -> {
                    headerDrag.cancel()
                    sheet.animate().translationY(0f).setDuration(160).start()
                }
                event.actionMasked == MotionEvent.ACTION_MOVE &&
                    headerDrag.move(event.rawX, event.rawY, atTop = true) -> {
                    sheet.animate().cancel()
                    sheet.translationY = headerDrag.distance
                }
                event.actionMasked == MotionEvent.ACTION_UP && headerDrag.dragging -> {
                    if (headerDrag.end()) dismiss() else sheet.animate().translationY(0f).setDuration(160).start()
                }
            }
            return true
        }
    }.apply {
        addView(title, FrameLayout.LayoutParams(-1, -1).apply { leftMargin = dp(44); rightMargin = dp(44) })
        addView(close, FrameLayout.LayoutParams(dp(44), -1, Gravity.END))
    }
    private val sheet: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(if (night) 0xff191919.toInt() else Color.WHITE) }
        clipToOutline = true
        addView(header, LinearLayout.LayoutParams(-1, dp(44)))
        addView(slot, LinearLayout.LayoutParams(-1, 0, 1f))
    }
    private val photos = NativeOfflineReaderPhotos(activity, web, slot, worker, { open && isActive() }) {
        web.loadUrl("https://appassets.androidplatform.net$it")
    }

    init {
        header.addView(photos.scope, FrameLayout.LayoutParams(dp(80), dp(24), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(12) })
        overlay.addView(sheet, FrameLayout.LayoutParams(-1, -1).apply { topMargin = dp(24) })
        overlay.setOnClickListener { dismiss() }
        try {
            configure(web) { open && isActive() }
        } catch (failure: Throwable) {
            runCatching { dismiss() }
            throw failure
        }
    }

    fun show(path: String, fragment: String?) {
        container.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        update(path)
        sheet.translationY = container.height.toFloat()
        sheet.animate().translationY(0f).setDuration(200).start()
        web.loadUrl("https://appassets.androidplatform.net$path" + fragment?.let { "#$it" }.orEmpty())
    }

    fun update(path: String) {
        val screen = document.screen(path) ?: return
        val photo = screen.kind == NativeOfflineThreadExportArchive.ReaderScreenKind.PHOTO
        replyScreen = screen.kind == NativeOfflineThreadExportArchive.ReaderScreenKind.SUBFLOOR
        val background = if (photo) Color.BLACK else if (night) 0xff191919.toInt() else Color.WHITE
        val foreground = if (night || photo) 0xffeeeeee.toInt() else 0xff000311.toInt()
        title.text = screen.title
        title.setTextColor(foreground)
        close.color = foreground
        close.cross = !photo
        header.setBackgroundColor(background)
        web.setBackgroundColor(background)
        photos.update(document.photo(path))
    }

    fun back() {
        val history = web.copyBackForwardList()
        fun kind(index: Int) = history.getItemAtIndex(index)?.url?.let(android.net.Uri::parse)?.encodedPath?.let(document::screen)?.kind
        if (kind(history.currentIndex) == NativeOfflineThreadExportArchive.ReaderScreenKind.PHOTO) {
            val previous = (history.currentIndex - 1 downTo 0).firstOrNull {
                kind(it) == NativeOfflineThreadExportArchive.ReaderScreenKind.SUBFLOOR
            }
            if (previous != null) { web.goBackOrForward(previous - history.currentIndex); return }
        }
        dismiss()
    }

    fun dismiss() {
        if (!open) return
        open = false
        try {
            sheet.animate().cancel()
            photos.close()
            container.removeView(overlay)
            slot.removeView(web)
            web.stopLoading()
        } finally {
            try { web.destroy() } finally { onClosed() }
        }
    }
}

/** Geometry is centred independently of font glyph metrics. */
internal class NativeOfflineReaderNavigationIcon(context: android.content.Context, cross: Boolean = false) : View(context) {
    var cross = cross
        set(value) { field = value; invalidate() }
    var color = Color.BLACK
        set(value) { field = value; invalidate() }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = context.resources.displayMetrics.density * 1.8f
    }
    override fun onDraw(canvas: Canvas) {
        pen.color = color
        val x = width / 2f
        val y = height / 2f
        val unit = context.resources.displayMetrics.density
        if (cross) {
            canvas.drawLine(x - 5 * unit, y - 5 * unit, x + 5 * unit, y + 5 * unit, pen)
            canvas.drawLine(x - 5 * unit, y + 5 * unit, x + 5 * unit, y - 5 * unit, pen)
        } else {
            canvas.drawLine(x + 3 * unit, y - 7 * unit, x - 3 * unit, y, pen)
            canvas.drawLine(x - 3 * unit, y, x + 3 * unit, y + 7 * unit, pen)
        }
    }
}
