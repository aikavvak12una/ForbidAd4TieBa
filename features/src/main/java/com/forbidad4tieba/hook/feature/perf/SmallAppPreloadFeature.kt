package com.forbidad4tieba.hook.feature.perf

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.SmallAppPreloadContract
import com.forbidad4tieba.hook.symbol.contract.SmallAppPreloadTarget
import io.github.libxposed.api.XposedInterface

internal val SmallAppPreloadFeature = FeatureDefinition.observed(
    id = "SmallAppPreloadHook",
    phase = FeaturePhase.POST_ATTACH,
    process = FeatureProcess.MAIN,
    enabled = { it.isSmallAppPreloadDisabled },
) { cl, _ ->
    val target = SmallAppPreloadContract.resolve(cl, symbols) ?: return@observed
    val api = XposedCompat.module ?: return@observed
    SmallAppPreloadHook.install(api, target) { ConfigManager.snapshot().isSmallAppPreloadDisabled }
}

internal object SmallAppPreloadHook {
    // Both direct and scheduled fills return false when skipped. The enable gate also governs reuse.
    fun install(api: XposedInterface, target: SmallAppPreloadTarget, enabled: () -> Boolean) {
        if (!enabled()) return
        RuntimeHooks.builder(api, target.fillPool, "SmallAppPreloadHook", "commonPoolFill").intercept { chain ->
            if (enabled() && chain.thisObject?.javaClass == target.commonHelperClass) false else chain.proceed()
        }
    }
}
