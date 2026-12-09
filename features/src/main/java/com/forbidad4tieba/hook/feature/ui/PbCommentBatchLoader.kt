package com.forbidad4tieba.hook.feature.ui

import android.os.Looper
import android.view.View
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.PbCommentBatchSymbols
import io.github.libxposed.api.XposedInterface
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

/** Binds one continuation to a visible page and its accepted native append request. */
internal class PbCommentBatchLoader(private val targets: PbCommentBatchSymbols) {
    private class Pending(request: Any, view: View, fragment: Any, var first: Int, var last: Int) {
        val gate = CommentBatchContinuation(request)
        val view = WeakReference(view)
        val fragment = WeakReference(fragment)
    }

    private val pending = WeakHashMap<Any, Pending>()
    // Scroll/prefetch hooks run strictly on the main looper; primitive/reference slots avoid
    // per-scroll allocations and reflection when no append request is accepted.
    private var scrollView: View? = null
    private var scrollOwner: Any? = null
    private var attemptVm: Any? = null
    private var attemptView: View? = null
    private var attemptOwner: Any? = null
    private var attemptFirst = -1
    private var attemptLast = -1
    private var requestVm: Any? = null
    private var requestView: View? = null
    private var requestOwner: Any? = null
    private var requestFirst = -1
    private var requestLast = -1
    private var requestPending: Pending? = null
    private var continuing = false
    @Volatile private var active = true

    fun install(api: XposedInterface) {
        val handles = ArrayList<XposedInterface.HookHandle>()
        fun add(method: Method, purpose: String, hooker: XposedInterface.Hooker) {
            handles += RuntimeHooks.builder(api, method, "PbCommentAutoLoadHook", "batch:$purpose").intercept { chain ->
                if (!enabled()) {
                    if (Looper.myLooper() == Looper.getMainLooper()) cancelAll()
                    chain.proceed()
                } else hooker.intercept(chain)
            }
        }
        try {
            add(targets.scroll, "scroll") { chain ->
                val prevView = scrollView
                val prevOwner = scrollOwner
                val dy = chain.args[2] as Int
                if (dy > 0) {
                    val view = chain.args[0] as View
                    if (view.isShown && view.isAttachedToWindow) {
                        scrollView = view
                        scrollOwner = chain.thisObject
                    } else {
                        scrollView = null
                        scrollOwner = null
                    }
                } else {
                    scrollView = null
                    scrollOwner = null
                }
                try { chain.proceed() } finally {
                    scrollView = prevView
                    scrollOwner = prevOwner
                }
            }
            add(targets.prefetch, "prefetch") { chain ->
                val prevVm = attemptVm
                val prevView = attemptView
                val prevOwner = attemptOwner
                val prevFirst = attemptFirst
                val prevLast = attemptLast
                val vm = requireNotNull(chain.thisObject)
                val currentView = scrollView
                val currentOwner = scrollOwner
                if (!continuing && currentView != null && currentOwner != null) {
                    val first = chain.args[0] as Int
                    val last = chain.args[1] as Int
                    pending[vm]?.takeIf { it.view.get() === currentView }?.let {
                        it.first = first
                        it.last = last
                    }
                    attemptVm = vm
                    attemptView = currentView
                    attemptOwner = currentOwner
                    attemptFirst = first
                    attemptLast = last
                } else {
                    attemptVm = null
                    attemptView = null
                    attemptOwner = null
                }
                try { chain.proceed() } finally {
                    attemptVm = prevVm
                    attemptView = prevView
                    attemptOwner = prevOwner
                    attemptFirst = prevFirst
                    attemptLast = prevLast
                }
            }
            add(targets.request, "request") { chain ->
                val vm = requireNotNull(chain.thisObject)
                cancel(vm) // Includes refresh, sorting and host-only changes, even if rejected as busy.
                val prevVm = requestVm
                val prevView = requestView
                val prevOwner = requestOwner
                val prevFirst = requestFirst
                val prevLast = requestLast
                val prevPending = requestPending
                val matched = attemptVm === vm && attemptView != null && attemptOwner != null &&
                    chain.args[1] === targets.appendRequestKind
                if (matched) {
                    requestVm = vm
                    requestView = attemptView
                    requestOwner = attemptOwner
                    requestFirst = attemptFirst
                    requestLast = attemptLast
                } else {
                    requestVm = null
                    requestView = null
                    requestOwner = null
                }
                requestPending = null
                var accepted = false
                try {
                    chain.proceed().also { accepted = it == true }
                } finally {
                    if (!accepted && requestPending != null) cancel(vm)
                    requestVm = prevVm
                    requestView = prevView
                    requestOwner = prevOwner
                    requestFirst = prevFirst
                    requestLast = prevLast
                    requestPending = prevPending
                }
            }
            add(targets.loading, "loading") { chain ->
                val result = chain.proceed()
                guarded {
                    val vm = requireNotNull(chain.thisObject)
                    val request = requireNotNull(chain.args[0])
                    if (chain.args[1] == true) {
                        val view = requestView
                        val owner = requestOwner
                        if (requestVm === vm && view != null && owner != null) {
                            val fragment = requireNotNull(targets.fragment.get(owner))
                            val state = Pending(request, view, fragment, requestFirst, requestLast)
                            requestPending = state
                            pending[vm] = state
                        }
                    } else pending[vm]?.let { state ->
                        state.gate.finish(request)
                        schedule(vm, state)
                    }
                }
                result
            }
            add(targets.commit, "commit") { chain ->
                val vm = requireNotNull(chain.thisObject)
                val state = pending[vm]?.takeIf { it.gate.matches(chain.args[0]) &&
                    chain.args[2] === targets.appendMode && chain.args[3] === targets.networkType }
                val before = if (state != null) guarded { size(vm) } else null
                val result = chain.proceed()
                if (state != null && before != null) guarded {
                    state.gate.commit(chain.args[0], result != null && size(vm) > before)
                    schedule(vm, state)
                }
                result
            }
            listOf(targets.pause, targets.destroyView).forEach { lifecycle ->
                add(lifecycle, lifecycle.name) { chain ->
                    val iterator = pending.entries.iterator()
                    while (iterator.hasNext()) {
                        val state = iterator.next().value
                        if (state.fragment.get() === chain.thisObject) {
                            state.gate.cancel()
                            iterator.remove()
                        }
                    }
                    chain.proceed()
                }
            }
            XposedCompat.log("[PbCommentAutoLoadHook] batch INSTALLED: hooks=${handles.size}, pages=2")
        } catch (failure: Throwable) {
            disable(failure)
            handles.asReversed().forEach { handle ->
                try { handle.unhook() } catch (rollback: Throwable) {
                    XposedCompat.log("[PbCommentAutoLoadHook] batch rollback FAILED: ${rollback.message}")
                }
            }
            throw failure
        }
    }

    private fun schedule(vm: Any, state: Pending) {
        if (!state.gate.queue()) return
        val view = state.view.get() ?: return cancel(vm)
        val weakVm = WeakReference(vm)
        if (!view.post {
            val owner = weakVm.get() ?: return@post
            if (pending[owner] !== state) return@post
            val currentView = state.view.get()
            if (!enabled() || currentView == null || !currentView.isAttachedToWindow ||
                !currentView.isShown || !currentView.hasWindowFocus() || state.fragment.get() == null) {
                cancel(owner)
                return@post
            }
            if (!state.gate.take()) return@post
            pending.remove(owner)
            guarded {
                // Only the distance check is widened for page two. Native end/loading/session guards stay active.
                val count = size(owner)
                if (state.first < 0 || state.last < state.first || state.last >= count) return@guarded
                continuing = true
                try { targets.prefetch.invoke(owner, state.first, state.last, count) }
                finally { continuing = false }
            }
        }) cancel(vm)
    }

    private fun size(vm: Any): Int = (targets.items.invoke(vm) as List<*>).size
    private fun enabled() = active && Looper.myLooper() == Looper.getMainLooper() &&
        ConfigManager.snapshot().isAutoLoadMoreEnabled
    private fun cancel(vm: Any) { pending.remove(vm)?.gate?.cancel() }
    private fun cancelAll() { pending.values.forEach { it.gate.cancel() }; pending.clear() }
    private fun disable(failure: Throwable) {
        if (!active) return
        active = false
        cancelAll()
        XposedCompat.log("[PbCommentAutoLoadHook] batch disabled: ${failure.message}")
        XposedCompat.log(failure)
    }
    private inline fun <T> guarded(block: () -> T): T? = try { block() } catch (failure: Throwable) {
        disable(failure)
        null
    }
}
