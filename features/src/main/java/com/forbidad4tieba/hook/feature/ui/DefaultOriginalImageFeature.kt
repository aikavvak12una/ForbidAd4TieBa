package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.symbol.contract.OriginalImageContract
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey

internal val DefaultOriginalImageFeature = FeatureDefinition.observed(
    id = "DefaultOriginalImageHook",
    phase = FeaturePhase.POST_ATTACH,
    process = FeatureProcess.IMAGE_VIEWER,
    enabled = { settings ->
        settings.isDefaultOriginalImageEnabled && available(HookFeatureKey.DEFAULT_ORIGINAL_IMAGE)
    },
    deferAfterLaunch = true,
) { cl, _ ->
    OriginalImageContract.resolveDefaultOriginalImageSymbols(cl, symbols)?.let { targets ->
        DefaultOriginalImageHook.hook(targets)
    }
}
