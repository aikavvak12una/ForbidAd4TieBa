package com.forbidad4tieba.hook.feature.ui

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.PbFloorDecorationsContract
import com.forbidad4tieba.hook.symbol.contract.PbFloorDecorationsTargets
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

internal val PbFloorDecorationsFeature = FeatureDefinition.observed(
    id = "PbFloorDecorationsHook",
    phase = FeaturePhase.SYMBOL,
    process = FeatureProcess.MAIN,
    enabled = { settings ->
        settings.isPbFloorDecorationsDisabled && available(HookFeatureKey.DISABLE_PB_FLOOR_DECORATIONS)
    },
    deferAfterLaunch = true,
) { cl, _ ->
    val targets = PbFloorDecorationsContract.resolve(cl, symbols) ?: return@observed
    val api = XposedCompat.module ?: return@observed
    PbFloorDecorationsHook.install(api, targets) { ConfigManager.snapshot().isPbFloorDecorationsDisabled }
}

internal object PbFloorDecorationsHook {
    private const val OWNER = "PbFloorDecorationsHook"
    private const val MAX_CONTEXT_UNWRAP_DEPTH = 8

    private val pendantBinding = BindingScope()
    private val bubbleBinding = BindingScope()

    fun install(
        api: XposedInterface,
        targets: PbFloorDecorationsTargets,
        viewContext: (View) -> Context? = { it.context },
        enabled: () -> Boolean,
    ) {
        if (!enabled() || !targets.hasAnyTarget) return
        fun onPostPage(receiver: Any?): Boolean = receiver is View && isPbContext(viewContext(receiver), targets.pbActivityClasses)
        var installed = 0

        targets.pendantDispatch?.let { (dispatchMethod, pendantGetterMethod) ->
            if (installPendantDispatchPair(api, dispatchMethod, pendantGetterMethod, ::onPostPage, enabled)) installed += 2
        }
        targets.pendantDynamic?.let { method ->
            if (installSingleNullArgInPb(api, method, "pendantDynamic", ::onPostPage, enabled)) installed++
        }
        targets.pendantStatic?.let { method ->
            if (installSingleNullArgInPb(api, method, "pendantStatic", ::onPostPage, enabled)) installed++
        }
        targets.pendantLayer?.let { method ->
            if (installSingleNullArgInPb(api, method, "pendantLayer", ::onPostPage, enabled)) installed++
        }

        targets.liveRingLottie?.let { method ->
            try {
                RuntimeHooks.builder(api, method, OWNER, "liveRingLottie").intercept { chain ->
                    if (enabled() && chain.args.getOrNull(0) == true && onPostPage(chain.thisObject)) {
                        chain.proceed(arrayOf(false))
                    } else {
                        chain.proceed()
                    }
                }
                installed++
            } catch (t: Throwable) {
                XposedCompat.logW("[$OWNER] liveRingLottie hook failed: ${t.message}")
            }
        }

        targets.customHeadInit?.let { method ->
            try {
                RuntimeHooks.builder(api, method, OWNER, "customHeadInit").intercept { chain ->
                    val result = chain.proceed()
                    if (enabled()) {
                        val view = chain.thisObject as? View
                        if (view != null && view.layerType == View.LAYER_TYPE_SOFTWARE && onPostPage(view)) {
                            view.setLayerType(View.LAYER_TYPE_NONE, null)
                        }
                    }
                    result
                }
                installed++
            } catch (t: Throwable) {
                XposedCompat.logW("[$OWNER] customHeadInit hook failed: ${t.message}")
            }
        }

        targets.commentFloorBubble?.let { method ->
            try {
                RuntimeHooks.builder(api, method, OWNER, "commentFloorBubble").intercept { chain ->
                    if (!enabled()) return@intercept chain.proceed()
                    val inPost = onPostPage(chain.thisObject)
                    bubbleBinding.during(inPost) {
                        if (inPost && chain.args.getOrNull(2) == true) {
                            chain.proceed(arrayOf(chain.args[0], chain.args[1], false))
                        } else chain.proceed()
                    }
                }
                installed++
                targets.themeBubbleV2?.let { getter ->
                    RuntimeHooks.builder(api, getter, OWNER, "themeBubbleV2").intercept { chain ->
                        if (enabled() && bubbleBinding.active) null else chain.proceed()
                    }
                    installed++
                }
            } catch (t: Throwable) {
                XposedCompat.logW("[$OWNER] floor bubble hook failed: ${t.message}")
            }
        }

        targets.threadSkin?.let { method ->
            try {
                RuntimeHooks.builder(api, method, OWNER, "threadSkin").intercept { chain ->
                    if (enabled() && chain.args.getOrNull(1) != null && onPostPage(chain.thisObject)) {
                        chain.proceed(arrayOf(chain.args.getOrNull(0), null, chain.args.getOrNull(2)))
                    } else {
                        chain.proceed()
                    }
                }
                installed++
            } catch (t: Throwable) {
                XposedCompat.logW("[$OWNER] threadSkin hook failed: ${t.message}")
            }
        }

        if (installed > 0) {
            XposedCompat.log("[$OWNER] hooks INSTALLED: count=$installed")
        }
    }

    private fun installPendantDispatchPair(
        api: XposedInterface,
        dispatchMethod: Method,
        pendantGetterMethod: Method,
        onPostPage: (Any?) -> Boolean,
        enabled: () -> Boolean,
    ): Boolean {
        var dispatchHandle: XposedInterface.HookHandle? = null
        try {
            dispatchHandle = RuntimeHooks.builder(api, dispatchMethod, OWNER, "pendantDispatch").intercept { chain ->
                if (!enabled()) return@intercept chain.proceed()
                pendantBinding.during(onPostPage(chain.args.getOrNull(0))) { chain.proceed() }
            }
            RuntimeHooks.builder(api, pendantGetterMethod, OWNER, "pendantGetter").intercept { chain ->
                if (enabled() && pendantBinding.active) null else chain.proceed()
            }
            return true
        } catch (t: Throwable) {
            try {
                dispatchHandle?.unhook()
            } catch (rollback: Throwable) {
                XposedCompat.logW("[$OWNER] pendant dispatch rollback failed: ${rollback.message}")
            }
            XposedCompat.logW("[$OWNER] pendantDispatch pair hook failed: ${t.message}")
            return false
        }
    }

    private fun installSingleNullArgInPb(
        api: XposedInterface,
        method: Method,
        purpose: String,
        onPostPage: (Any?) -> Boolean,
        enabled: () -> Boolean,
    ): Boolean {
        return try {
            RuntimeHooks.builder(api, method, OWNER, purpose).intercept { chain ->
                if (enabled() && chain.args.getOrNull(0) != null && onPostPage(chain.thisObject)) {
                    chain.proceed(arrayOf(null))
                } else {
                    chain.proceed()
                }
            }
            true
        } catch (t: Throwable) {
            XposedCompat.logW("[$OWNER] $purpose hook failed: ${t.message}")
            false
        }
    }

    /** A nested bind for another page temporarily restores the host getter on this thread. */
    private class BindingScope {
        private val current = ThreadLocal<Boolean>()
        val active get() = current.get() == true

        inline fun during(inPost: Boolean, call: () -> Any?): Any? {
            val outer = active
            if (outer == inPost) return call()
            if (inPost) current.set(true) else current.remove()
            return try {
                call()
            } finally {
                if (outer) current.set(true) else current.remove()
            }
        }
    }

    private fun isPbContext(context: Context?, pbActivityClasses: List<Class<*>>): Boolean {
        var current = context
        var depth = 0
        while (current != null && depth < MAX_CONTEXT_UNWRAP_DEPTH) {
            if (pbActivityClasses.any { it.isInstance(current) }) return true
            current = (current as? ContextWrapper)?.baseContext
            depth++
        }
        return false
    }
}
