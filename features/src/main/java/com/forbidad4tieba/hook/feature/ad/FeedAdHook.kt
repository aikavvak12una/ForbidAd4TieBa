package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.symbol.model.FeedAdSymbols
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.InstallOutcome
import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.core.OwnedHookSet
import io.github.libxposed.api.XposedInterface
import com.forbidad4tieba.hook.core.XposedCompat
import java.lang.reflect.Method

object FeedAdHook {
    private val installedMethods by lazy {
        OwnedHookSet<Method, XposedInterface.HookHandle> { it.unhook() }
    }
    internal fun hook(targets: FeedAdSymbols): InstallOutcome {
        val mod = XposedCompat.module ?: return InstallOutcome.skipped("module unavailable")
        val methods = listOfNotNull(targets.setListMethod, targets.loadMoreMethod).distinct()
        val before = installedMethods.size()
        val failures = ArrayList<String>()
        for (method in methods) {
            try {
                installedMethods.install(method) {
                    RuntimeHooks.builder(mod, method, "FeedAdHook", "hookTemplateAdapterSetList:method").intercept { chain ->
                        val list = chain.args.firstOrNull() as? List<*>
                        if (list != null) {
                            val filtered = filterList(list, targets, chain.thisObject)
                            if (filtered !== list) return@intercept chain.proceed(arrayOf<Any?>(filtered))
                        }
                        chain.proceed()
                    }
                }
            } catch (failure: Throwable) {
                failures += "${method.declaringClass.name}.${method.name}: ${failure.message}"
            }
        }
        val count = methods.count(installedMethods::contains)
        val state = when {
            count == 0 -> InstallState.FAILED
            failures.isNotEmpty() -> InstallState.PARTIAL
            installedMethods.size() == before -> InstallState.ALREADY_INSTALLED
            else -> InstallState.INSTALLED
        }
        return InstallOutcome(state, count, failures.takeIf { it.isNotEmpty() }?.joinToString("; "))
    }

    internal fun filterList(
        list: List<*>,
        targets: FeedAdSymbols,
        adapter: Any?,
    ): List<*> {
        val settings = ConfigManager.snapshot()
        val blockFeedAds = settings.isFeedAdBlockEnabled
        val blockRecommendBanner = settings.isStrategyAdBlockEnabled
        val rules = when {
            targets.customPostAdapterClass?.isInstance(adapter) == true -> settings.customPostRules
            adapter != null &&
                targets.customPostForumAdapterClass?.isInstance(adapter) == true &&
                isAllowedForumCustomPostTab(targets.forumTabIdReader?.invoke(adapter)) ->
                settings.customPostRules?.forForum
            else -> null
        }
        val customPostFilter = targets.customPostFilter
        if (customPostFilter != null && rules != null) {
            return CustomPostCardBlockHook.filterList(
                list = list,
                targets = customPostFilter,
                rules = rules,
                isAd = if (blockFeedAds || blockRecommendBanner) {
                    { key -> shouldBlock(key, blockFeedAds, blockRecommendBanner) }
                } else {
                    null
                },
            )
        }
        if (!blockFeedAds && !blockRecommendBanner) return list
        return filterItems(list, targets.templateKeyMethod, blockFeedAds, blockRecommendBanner)
    }

    private fun filterItems(
        list: List<*>,
        templateKeyMethod: Method,
        blockFeedAds: Boolean,
        blockRecommendBanner: Boolean,
    ): List<*> = filterBlockedItems(list) { _, item ->
        val key = item?.let { getTemplateKey(it, templateKeyMethod) }
        val block = key != null && shouldBlock(key, blockFeedAds, blockRecommendBanner)
        if (block) BlockCountStats.recordAdOnce(item)
        block
    }

    private fun shouldBlock(key: String, blockFeedAds: Boolean, blockRecommendBanner: Boolean): Boolean {
        return (blockRecommendBanner && key == "recommend_banner") || (blockFeedAds && isAdKey(key))
    }

    private fun isAdKey(key: String): Boolean {
        return key.startsWith("ad_card_") ||
            key.startsWith("fun_ad_card_") ||
            key in AD_KEYS
    }

    private fun getTemplateKey(item: Any, method: Method): String? {
        if (!method.declaringClass.isInstance(item)) return null
        return try {
            method.invoke(item) as? String
        } catch (_: Throwable) {
            null
        }
    }

    private fun isAllowedForumCustomPostTab(tabId: Int?): Boolean =
        tabId == FORUM_TAB_ID_HOT || tabId == FORUM_TAB_ID_LATEST

    private const val FORUM_TAB_ID_HOT = 1
    private const val FORUM_TAB_ID_LATEST = 503

    private val AD_KEYS = setOf(
        "video_ad",
        "feed_ad_video",
        "frs_empty_advert",
        "bawu_score_card",
        "commerce",
        "banner",
        "game",
    )

}
