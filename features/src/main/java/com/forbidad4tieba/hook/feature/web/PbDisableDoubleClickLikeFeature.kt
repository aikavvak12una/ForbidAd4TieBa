package com.forbidad4tieba.hook.feature.web

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.HookInstallContext
import com.forbidad4tieba.hook.config.SettingsSnapshot
import com.forbidad4tieba.hook.symbol.contract.PbDoubleClickLikeContract
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey

internal val PbDisableDoubleClickLikeFeature = FeatureDefinition.observed(
    id = "PbDisableDoubleClickLikeHook",
    phase = FeaturePhase.SYMBOL,
    process = FeatureProcess.MAIN,
    deferAfterLaunch = true,
    enabled = { settings -> canInstallPbDoubleClickLike(settings) },
) { cl, _ ->
    PbDoubleClickLikeContract.resolvePbDoubleClickLikeSymbols(cl, symbols)?.let { targets ->
        PbDisableDoubleClickLikeHook.hook(targets)
    }
}

internal fun HookInstallContext.canInstallPbDoubleClickLike(settings: SettingsSnapshot): Boolean {
    return settings.isPbDoubleClickLikeDisabled &&
        available(HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE)
}
