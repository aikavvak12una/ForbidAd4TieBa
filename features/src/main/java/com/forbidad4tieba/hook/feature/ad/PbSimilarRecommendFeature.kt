package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.PbSimilarRecommendContract
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

internal val PbSimilarRecommendFeature = FeatureDefinition.observed(
    id = "PbSimilarRecommendHook",
    phase = FeaturePhase.SYMBOL,
    process = FeatureProcess.MAIN,
    enabled = { settings ->
        settings.isPbSimilarRecommendFilterEnabled && available(HookFeatureKey.FILTER_PB_SIMILAR_RECOMMEND)
    },
    deferAfterLaunch = true,
) { cl, _ ->
    val target = PbSimilarRecommendContract.resolve(cl, symbols) ?: return@observed
    val api = XposedCompat.module ?: return@observed
    PbSimilarRecommendHook.install(api, target) { ConfigManager.snapshot().isPbSimilarRecommendFilterEnabled }
}

internal object PbSimilarRecommendHook {
    // Short-circuits the single LegacyHeaderBusinessKt helper that inserts both SimilarTitleView
    // and ThreadCardView into the PB list, returning the unchanged index so callers exit without
    // falling through to fallback ad/recommendation insertion paths.
    fun install(api: XposedInterface, target: Method, enabled: () -> Boolean) {
        if (!enabled()) return
        RuntimeHooks.builder(api, target, "PbSimilarRecommendHook", "insert").intercept { chain ->
            if (enabled()) {
                chain.args.getOrNull(2) as? Int ?: 0
            } else {
                chain.proceed()
            }
        }
        XposedCompat.log("[PbSimilarRecommendHook] hook INSTALLED: ${target.declaringClass.name}.${target.name}")
    }
}
