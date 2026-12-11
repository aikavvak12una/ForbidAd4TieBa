package com.forbidad4tieba.hook.feature.ui

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.InstallOutcome
import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.LzlStylePreferences
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.LzlFontScaleContract
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.LzlFontScaleTargets
import io.github.libxposed.api.XposedInterface
import kotlin.math.roundToInt

internal val LzlFontScaleFeature = FeatureDefinition.single(
    id = "LzlFontScaleHook",
    phase = FeaturePhase.POST_ATTACH,
    process = FeatureProcess.MAIN,
    enabled = {
        it.lzlFontScalePercent != LzlStylePreferences.DEFAULT_FONT_SCALE_PERCENT &&
            available(HookFeatureKey.LZL_FONT_SCALE)
    },
    deferAfterLaunch = true,
) { cl, _ -> LzlFontScaleHook.install(LzlFontScaleContract.resolve(cl, symbols)) }

internal object LzlFontScaleHook {
    private var runtime: LzlFontScaleRuntime? = null

    @Synchronized
    fun install(targets: LzlFontScaleTargets?): InstallOutcome {
        if (ConfigManager.snapshot().lzlFontScalePercent == LzlStylePreferences.DEFAULT_FONT_SCALE_PERCENT) {
            return InstallOutcome.skipped("default scale 100%")
        }
        val api = XposedCompat.module ?: return InstallOutcome.skipped("module unavailable")
        runtime?.takeIf { it.active }?.let { return InstallOutcome(InstallState.ALREADY_INSTALLED, it.handleCount) }
        val remaining = runtime?.release().orEmpty()
        if (remaining.isNotEmpty()) {
            return InstallOutcome(InstallState.ROLLBACK_FAILED, runtime!!.handleCount, remaining.joinToString())
        }
        runtime = null
        if (targets == null) return InstallOutcome.skipped("complete LZL font scale targets unavailable")
        val next = LzlFontScaleRuntime(api, targets) { ConfigManager.snapshot().lzlFontScalePercent }
        val result = next.install()
        if (next.handleCount > 0) runtime = next
        return result
    }
}

/**
 * Scales LZL rich-text metrics via TbConfig (with thread-local context routing for shared getters)
 * and scales non-TbRichTextView sub-elements (username, footer time/IP/likes, expand labels) once
 * on view construction so scrolling incurs zero extra view traversal.
 */
internal class LzlFontScaleRuntime(
    private val api: XposedInterface,
    private val targets: LzlFontScaleTargets,
    private val scalePercent: () -> Int,
) {
    private val handles = ArrayList<XposedInterface.HookHandle>()
    private val lzlContextDepth = object : ThreadLocal<IntArray>() {
        override fun initialValue(): IntArray = IntArray(1)
    }

    @Volatile
    var active = false
        private set

    val handleCount: Int get() = handles.size

    fun install(): InstallOutcome {
        if (scalePercent() == LzlStylePreferences.DEFAULT_FONT_SCALE_PERCENT) {
            return InstallOutcome.skipped("default scale 100%")
        }
        if (active) return InstallOutcome(InstallState.ALREADY_INSTALLED, handleCount)
        try {
            targets.lzlContextMethods.forEach { method ->
                handles += RuntimeHooks.builder(
                    api,
                    method,
                    "LzlFontScaleHook",
                    "Context.${method.declaringClass.simpleName}.${method.name}",
                ).intercept { chain ->
                    if (!active) return@intercept chain.proceed()
                    val depth = lzlContextDepth.get()!!
                    depth[0]++
                    try {
                        chain.proceed()
                    } finally {
                        depth[0]--
                    }
                }
            }

            targets.sharedConfigGetters.forEach { method ->
                handles += RuntimeHooks.builder(
                    api,
                    method,
                    "LzlFontScaleHook",
                    "Shared.${method.name}",
                ).intercept { chain ->
                    val result = chain.proceed()
                    if (!active) return@intercept result
                    val depth = lzlContextDepth.get()
                    if (depth == null || depth[0] <= 0) return@intercept result
                    scaleIntPx(result, scalePercent())
                }
            }

            targets.lzlConfigGetters.forEach { method ->
                handles += RuntimeHooks.builder(
                    api,
                    method,
                    "LzlFontScaleHook",
                    "Lzl.${method.name}",
                ).intercept { chain ->
                    val result = chain.proceed()
                    if (!active) return@intercept result
                    scaleIntPx(result, scalePercent())
                }
            }

            targets.lzlViewConstructors.forEach { ctor ->
                handles += RuntimeHooks.builder(
                    api,
                    ctor,
                    "LzlFontScaleHook",
                    "View.${ctor.declaringClass.simpleName}",
                ).intercept { chain ->
                    val result = chain.proceed()
                    if (!active) return@intercept result
                    val percent = scalePercent()
                    if (percent != LzlStylePreferences.DEFAULT_FONT_SCALE_PERCENT) {
                        val view = chain.thisObject as? View
                        if (view != null) {
                            scaleSubtreeTextViews(view, percent, targets.richTextViewClass)
                        }
                    }
                    result
                }
            }

            check(handles.all(RuntimeHooks::ownsActiveHandle)) { "An inactive LZL font scale handle remains" }

            // Optional point: independent LZL page item ViewHolder.
            targets.subPbItemHolderConstructor?.let { ctor ->
                try {
                    val holderHandle = RuntimeHooks.builder(
                        api,
                        ctor,
                        "LzlFontScaleHook",
                        "SubPbHolder",
                    ).intercept { chain ->
                        val result = chain.proceed()
                        if (!active) return@intercept result
                        val percent = scalePercent()
                        if (percent != LzlStylePreferences.DEFAULT_FONT_SCALE_PERCENT) {
                            val itemView = chain.args.getOrNull(1) as? View
                            if (itemView != null) {
                                scaleSubtreeTextViews(itemView, percent, targets.richTextViewClass)
                            }
                        }
                        result
                    }
                    if (RuntimeHooks.ownsActiveHandle(holderHandle)) {
                        handles += holderHandle
                    }
                } catch (optionalFailure: Throwable) {
                    XposedCompat.logW("[LzlFontScaleHook] optional SubPbHolder hook failed: ${optionalFailure.message}")
                }
            }

            active = true
            return InstallOutcome(InstallState.INSTALLED, handleCount)
        } catch (failure: Throwable) {
            val errors = release()
            return InstallOutcome(
                if (errors.isEmpty()) InstallState.ROLLED_BACK else InstallState.ROLLBACK_FAILED,
                handleCount,
                (listOf(failure.message.orEmpty()) + errors).joinToString("; "),
            )
        }
    }

    fun release(): List<String> {
        active = false
        val errors = ArrayList<String>()
        for (index in handles.lastIndex downTo 0) {
            try {
                handles[index].unhook()
                handles.removeAt(index)
            } catch (failure: Throwable) {
                errors += failure.message.orEmpty()
            }
        }
        return errors
    }

    companion object {
        internal fun scaleIntPx(raw: Any?, percent: Int): Any? {
            if (raw !is Int || raw <= 0 || percent == LzlStylePreferences.DEFAULT_FONT_SCALE_PERCENT) return raw
            return (raw * percent / 100f).roundToInt().coerceAtLeast(1)
        }

        internal fun scaleSubtreeTextViews(root: View, percent: Int, richTextViewClass: Class<*>) {
            if (percent == LzlStylePreferences.DEFAULT_FONT_SCALE_PERCENT) return
            if (richTextViewClass.isInstance(root)) return
            val factor = percent / 100f
            scaleSubtreeRecursive(root, factor, richTextViewClass)
        }

        private fun scaleSubtreeRecursive(view: View, factor: Float, richTextViewClass: Class<*>) {
            if (richTextViewClass.isInstance(view)) return
            if (view is TextView) {
                val currentPx = view.textSize
                if (currentPx > 0f) {
                    view.setTextSize(TypedValue.COMPLEX_UNIT_PX, (currentPx * factor).coerceAtLeast(1f))
                }
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    scaleSubtreeRecursive(view.getChildAt(i), factor, richTextViewClass)
                }
            }
        }
    }
}
