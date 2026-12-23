package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.HookInstallEntry
import com.forbidad4tieba.hook.InstallOutcome
import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.ImageMediaContract
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.ui.UiText
import java.util.concurrent.CompletableFuture

internal val ImageUploadFeature = FeatureDefinition(
    id = "ImageUploadHook",
    phase = FeaturePhase.SYMBOL,
    process = FeatureProcess.MAIN,
    deferAfterLaunch = true,
) { context, settings ->
    val protect = settings.isSafeUploadStripMetadataEnabled
    val key = if (protect) HookFeatureKey.SAFE_UPLOAD_STRIP_METADATA else HookFeatureKey.PREFER_ORIGINAL_UPLOAD
    if ((!protect && !settings.isPreferOriginalUploadEnabled) || !context.available(key)) {
        emptyList()
    } else {
        listOf(HookInstallEntry("ImageUploadHook", key) { cl ->
            val targets = ImageMediaContract.resolveImageUploadSymbols(cl, context.symbols)
                ?: return@HookInstallEntry InstallOutcome(InstallState.FAILED,
                    reason = if (protect) UiText.Settings.SAFE_UPLOAD_UNAVAILABLE else "no upload targets")
            val outcome = ImageUploadHook.hook(targets, protect)
            if (protect && outcome == null) ConfigManager.getAppContext()?.let { app ->
                // Reclaim the final batch even when the user never stages another upload.
                CompletableFuture.runAsync {
                    val external = runCatching { app.getExternalFilesDir(null) }
                        .onFailure { XposedCompat.logW("[ImageUploadHook] external cache unavailable: ${it.javaClass.simpleName}") }
                        .getOrNull()
                    SafeUploadSanitizer.pruneExpired(app.cacheDir, external)
                }
            }
            outcome
        })
    }
}
