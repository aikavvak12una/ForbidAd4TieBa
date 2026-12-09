package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.InstallOutcome
import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.LzlStyle
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.LzlStyleContract
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.LzlStyleTargets
import io.github.libxposed.api.XposedInterface

internal val LzlStyleFeature = FeatureDefinition.single(
    id = "LzlStyleHook", phase = FeaturePhase.POST_ATTACH, process = FeatureProcess.MAIN,
    enabled = { it.lzlStyle != null && available(HookFeatureKey.LZL_STYLE) },
    deferAfterLaunch = true,
) { cl, _ -> LzlStyleHook.install(LzlStyleContract.resolve(cl, symbols)) }

internal object LzlStyleHook {
    private var runtime: LzlStyleRuntime? = null

    @Synchronized fun install(targets: LzlStyleTargets?): InstallOutcome {
        if (ConfigManager.snapshot().lzlStyle == null) return InstallOutcome.skipped("config disabled")
        val api = XposedCompat.module ?: return InstallOutcome.skipped("module unavailable")
        runtime?.takeIf { it.active }?.let { return InstallOutcome(InstallState.ALREADY_INSTALLED, it.handleCount) }
        val remaining = runtime?.release().orEmpty()
        if (remaining.isNotEmpty()) return InstallOutcome(InstallState.ROLLBACK_FAILED, runtime!!.handleCount, remaining.joinToString())
        runtime = null
        if (targets == null) return InstallOutcome.skipped("complete comment style group unavailable")
        val next = LzlStyleRuntime(api, targets) { ConfigManager.snapshot().lzlStyle }
        val result = next.install()
        if (next.handleCount > 0) runtime = next
        return result
    }
}

/** The four flags cooperate: partial installation must never select a different host experiment. */
internal class LzlStyleRuntime(
    private val api: XposedInterface,
    private val targets: LzlStyleTargets,
    private val style: () -> LzlStyle?,
) {
    private val handles = ArrayList<XposedInterface.HookHandle>()
    @Volatile var active = false
        private set
    val handleCount: Int get() = handles.size

    fun install(): InstallOutcome {
        if (style() == null) return InstallOutcome.skipped("config disabled")
        if (active) return InstallOutcome(InstallState.ALREADY_INSTALLED, handleCount)
        try {
            targets.methods.forEach { (role, method) ->
                handles += RuntimeHooks.builder(api, method, "LzlStyleHook", role.name).intercept { chain ->
                    if (!active) return@intercept chain.proceed()
                    val selected = style() ?: return@intercept chain.proceed()
                    selected.experiment == role
                }
            }
            check(handles.all(RuntimeHooks::ownsActiveHandle)) { "An inactive comment style handle remains" }
            active = true
            return InstallOutcome(InstallState.INSTALLED, handleCount)
        } catch (failure: Throwable) {
            val errors = release()
            return InstallOutcome(if (errors.isEmpty()) InstallState.ROLLED_BACK else InstallState.ROLLBACK_FAILED,
                handleCount, (listOf(failure.message.orEmpty()) + errors).joinToString("; "))
        }
    }

    fun release(): List<String> {
        active = false
        val errors = ArrayList<String>()
        for (index in handles.lastIndex downTo 0) {
            try { handles[index].unhook(); handles.removeAt(index) }
            catch (failure: Throwable) { errors += failure.message.orEmpty() }
        }
        return errors
    }
}
