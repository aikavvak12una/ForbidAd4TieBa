package com.forbidad4tieba.hook.feature.ui

import android.os.Handler
import android.os.Looper
import android.app.Application
import com.forbidad4tieba.hook.FeatureDefinition
import com.forbidad4tieba.hook.FeaturePhase
import com.forbidad4tieba.hook.FeatureProcess
import com.forbidad4tieba.hook.config.SimpleToggle
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.contract.NativeOfflineFavoriteArchiveContract
import com.forbidad4tieba.hook.symbol.model.NativeOfflineFavoriteArchiveTargets
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialCurrentPageTargets
import com.forbidad4tieba.hook.ui.ModuleForegroundActivityTracker
import java.lang.ref.WeakReference

internal val NativeOfflineFavoriteArchiveFeature = FeatureDefinition.observed(
    id = "NativeOfflineFavoriteArchive",
    phase = FeaturePhase.SYMBOL,
    process = FeatureProcess.MAIN,
    toggle = SimpleToggle.ARCHIVE_THREAD_ON_FAVORITE,
    deferAfterLaunch = true,
) { loader, _ ->
    val currentPage = NativeOfflineFavoriteArchiveContract.restoreCurrentPage(loader, symbols)
    val favorite = NativeOfflineFavoriteArchiveContract.resolve(loader, symbols)
    if (currentPage != null && favorite != null) {
        if (NativeOfflineTrial.enableCurrentPage(currentPage)) {
            try {
                NativeOfflineTrial.installInlineReplies(NativeOfflineFavoriteArchiveContract.restoreInlineReplies(loader, symbols))
                NativeOfflineFavoriteArchiveHook.install(favorite, currentPage)
                NativeOfflineFavoriteRevisit(checkNotNull(ConfigManager.getAppContext() as? Application), currentPage).register()
            } catch (failure: Throwable) {
                NativeOfflineTrial.clearCurrentPage()
                throw failure
            }
        }
    }
}

private object NativeOfflineFavoriteArchiveHook {
    private const val TAG = "NativeOfflineFavoriteArchive"
    private val main = Handler(Looper.getMainLooper())

    fun install(targets: NativeOfflineFavoriteArchiveTargets, currentPage: NativeOfflineTrialCurrentPageTargets) {
        val api = XposedCompat.module ?: return
        RuntimeHooks.builder(api, targets.collectCallback, TAG, "archiveSuccessfulFavorite").intercept { chain ->
            if (!ConfigManager.snapshot()[SimpleToggle.ARCHIVE_THREAD_ON_FAVORITE]) return@intercept chain.proceed()
            val foreground = ModuleForegroundActivityTracker.currentActivity()
            // Updating a favorite's reading floor can complete after returning to the collection list.
            if (foreground == null || !currentPage.isPageActivity(foreground)) return@intercept chain.proceed()
            val page = WeakReference(foreground)
            val account = NativeOfflineTrial.currentAccount()
            val threadId = try {
                targets.successfulCollectThreadId(chain.thisObject, chain.args[0])
            } catch (failure: Throwable) {
                XposedCompat.logW("[$TAG] invalid collection result: ${failure.javaClass.simpleName}")
                null
            }
            chain.proceed().also {
                if (threadId != null && account != null) main.post {
                    if (!ConfigManager.snapshot()[SimpleToggle.ARCHIVE_THREAD_ON_FAVORITE]) return@post
                    page.get()?.takeIf { ModuleForegroundActivityTracker.currentActivity() === it }?.let { activity ->
                        NativeOfflineTrial.saveCurrentPage(activity, threadId, account)
                    }
                }
            }
        }
    }
}
