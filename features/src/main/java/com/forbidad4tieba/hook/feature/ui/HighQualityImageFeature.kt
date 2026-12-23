package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.symbol.contract.ImageMediaContract
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey

internal val HighQualityImageFeature = FeatureDefinition.observed(
    id = "HighQualityImageHook",
    phase = FeaturePhase.POST_ATTACH,
    process = FeatureProcess.IMAGE_VIEWER,
    enabled = { settings ->
        settings.isPreferHighQualityImageEnabled && available(HookFeatureKey.PREFER_HIGH_QUALITY_IMAGE)
    },
    deferAfterLaunch = true,
) { cl, _ ->
    ImageMediaContract.resolveHighQualityImageSymbols(cl, symbols)?.let { targets ->
        HighQualityImageHook.hook(targets)
    }
}
