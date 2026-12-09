package com.forbidad4tieba.hook.feature.perf

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.SwanPreloadContract
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

internal val SwanPreloadFeature = FeatureDefinition.observed(
    id = "SwanPreloadHook", phase = FeaturePhase.POST_ATTACH, process = FeatureProcess.MAIN,
    enabled = { it.isSwanPreloadDisabled },
) { cl, _ ->
    val targets = buildList {
        SwanPreloadContract.resolve(cl, symbols)?.let(::addAll)
        SwanPreloadContract.resolveStartupTask(cl)?.let(::add)
    }
    val api = XposedCompat.module
    if (targets.isNotEmpty() && api != null) {
        SwanPreloadHook.install(api, targets) { ConfigManager.snapshot().isSwanPreloadDisabled }
    }
}

internal object SwanPreloadHook {
    // Process-preload producers and eager cold-start SDK init task can be suppressed independently;
    // explicit mini-program launches still initialize on demand and use the shared client binding.
    fun install(api: XposedInterface, targets: List<Method>, enabled: () -> Boolean) {
        if (!enabled()) return
        for (method in targets) RuntimeHooks.builder(api, method, "SwanPreloadHook", "producer").intercept { chain ->
            if (enabled()) null else chain.proceed()
        }
    }
}
