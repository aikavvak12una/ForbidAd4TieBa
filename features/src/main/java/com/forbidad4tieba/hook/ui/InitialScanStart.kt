package com.forbidad4tieba.hook.ui

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver

/** Runs once outside traversal and focus dispatch. All callbacks run on the main looper. */
internal class InitialScanStart(
    private val post: (Runnable, Long) -> Unit,
    private val detach: (InitialScanStart) -> Unit,
    private val start: () -> Unit,
) : ViewTreeObserver.OnDrawListener, ViewTreeObserver.OnWindowFocusChangeListener, Runnable {
    private var pending = true
    private var drawn = false
    private var focused = false

    override fun onDraw() {
        if (!pending || drawn) return
        drawn = true
        // Multi-window can leave a visible window unfocused. A slow first layout
        // must never consume this timeout or start the next window ahead of it.
        post(this, if (focused) 0L else FOCUS_TIMEOUT_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (focused == hasFocus) return
        focused = hasFocus
        if (pending && drawn && focused) post(this, 0L)
    }

    override fun run() {
        if (!pending || !drawn) return
        cancel()
        start()
    }

    fun cancel() {
        if (!pending) return
        pending = false
        detach(this)
    }

    companion object {
        private const val FOCUS_TIMEOUT_MS = 5_000L

        fun afterFirstFrame(view: View, start: () -> Unit): InitialScanStart {
            val ui = Handler(Looper.getMainLooper())
            val task = InitialScanStart(
                post = { runnable, delay -> ui.postDelayed(runnable, delay) },
                detach = { listener ->
                    ui.removeCallbacks(listener)
                    // The observer can change when a view first attaches to its window.
                    view.viewTreeObserver.apply {
                        removeOnDrawListener(listener)
                        removeOnWindowFocusChangeListener(listener)
                    }
                },
                start = { if (view.isAttachedToWindow) start() },
            )
            view.viewTreeObserver.apply {
                addOnDrawListener(task)
                addOnWindowFocusChangeListener(task)
            }
            task.onWindowFocusChanged(view.hasWindowFocus())
            if (view.isAttachedToWindow) view.invalidate()
            return task
        }
    }
}
