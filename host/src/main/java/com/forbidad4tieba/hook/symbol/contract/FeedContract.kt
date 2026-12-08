package com.forbidad4tieba.hook.symbol.contract

import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.contract.CapabilityPolicy.combineSubFeatureStatuses
import com.forbidad4tieba.hook.symbol.contract.CapabilityPolicy.statusFromMissing
import com.forbidad4tieba.hook.symbol.contract.RestoredMembers.resolveMethodByCachedSpec
import com.forbidad4tieba.hook.symbol.model.CustomPostCardFilterSymbols
import com.forbidad4tieba.hook.symbol.model.FeedAdSymbols
import com.forbidad4tieba.hook.symbol.model.FeedInfoLogSchema
import com.forbidad4tieba.hook.symbol.model.FeedInfoLogSymbols
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.scan.FeedCardSchemaSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.FeedCardSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.FeedTemplateSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.ForumTabBundleSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.RecommendCardSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.ScanReflection
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Owns the cached descriptors and host rules for this capability. */
object FeedContract : SymbolContract("Feed") {
    val feedTemplateKeyMethod = text("feedTemplateKeyMethod")
    val feedTemplatePayloadMethod = text("feedTemplatePayloadMethod")
    val feedTemplateLoadMoreMethod = text("feedTemplateLoadMoreMethod")
    val feedCustomPostAdapterClass = text("feedCustomPostAdapterClass")
    val feedCustomPostForumAdapterClass = text("feedCustomPostForumAdapterClass")
    val feedForumTabBundleSpec = text("feedForumTabBundleSpec")
    val feedCardBindMethod = text("feedCardBindMethod")
    val feedCardBindMethodSpec = text("feedCardBindMethodSpec")
    val feedCardDataListField = text("feedCardDataListField")
    val feedCardSchemaGetterSpec = text("feedCardSchemaGetterSpec")
    val feedHeadParamsField = text("feedHeadParamsField")
    val feedRecommendCardNestedDataMethod = text("feedRecommendCardNestedDataMethod")
    val feedRecommendCardNestedDataListField = text("feedRecommendCardNestedDataListField")

    private val templateKey = SymbolDependencies(feedTemplateKeyMethod)
    private val payload = SymbolDependencies(feedTemplatePayloadMethod)
    private val loadMore = SymbolDependencies(feedTemplateLoadMoreMethod)
    private val customScope = SymbolDependencies(feedCustomPostAdapterClass)
    private val forumScope = SymbolDependencies(feedCustomPostForumAdapterClass, feedForumTabBundleSpec)
    private val customRequired = templateKey + payload + loadMore + SymbolDependencies(feedCardDataListField, feedCardBindMethodSpec)
    private val headParams = SymbolDependencies(feedHeadParamsField)
    private val topicSchema = SymbolDependencies(feedCardSchemaGetterSpec)
    private val recommendCard = SymbolDependencies(feedRecommendCardNestedDataMethod, feedRecommendCardNestedDataListField)
    private val customOptional = headParams + topicSchema + recommendCard

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) = with(scan) {
        runScanInto("FeedTemplateHook", output) { staged ->
            FeedTemplateSymbolScanner.scan(cl, logger, staged)
        }
        output[feedCustomPostAdapterClass] = runScanStep("CustomPostCardBlockHook.Scope", logger, scanErrors, null) {
            FeedTargetRestoration.customPostAdapter(cl, StableTiebaHookPoints.HOME_TEMPLATE_ADAPTER_CLASS)?.name
        }
        output[feedCustomPostForumAdapterClass] = runScanStep("CustomPostCardBlockHook.ForumScope", logger, scanErrors, null) {
            FeedTargetRestoration.customPostAdapter(
                cl, StableTiebaHookPoints.FORUM_TEMPLATE_ADAPTER_CLASS, StableTiebaHookPoints.FORUM_TEMPLATE_ADAPTER_CLASS,
            )?.name
        }
        output[feedForumTabBundleSpec] = runScanStep("CustomPostCardBlockHook.ForumTabScope", logger, scanErrors, null) {
            ForumTabBundleSymbolScanner.scan(context, cl, logger)
        }
        runScanInto("FeedInfoLogHook.Bind", output) { staged ->
            FeedCardSymbolScanner.scanBind(cl, logger, staged)
        }
        output[FeedContract.feedCardSchemaGetterSpec] =
            runScanStep("CustomPostCardBlockHook.TopicSchema", logger, scanErrors, null) {
                FeedCardSchemaSymbolScanner.scan(context, cl, output[FeedContract.feedCardBindMethodSpec], logger)
            }
        runScanInto("CustomPostCardBlockHook.FeedHeadParams", output) { staged ->
            FeedCardSymbolScanner.scanHeadParams(cl, logger, staged)
        }
        runScanInto("CustomPostCardBlockHook.RecommendCard", output) { staged ->
            RecommendCardSymbolScanner.scanNestedData(cl, logger, staged)
        }
    }

    fun resolveFeedAdSymbols(
        cl: ClassLoader,
        symbols: HookSymbols?,
        includeCustomPostFilter: Boolean = false,
    ): FeedAdSymbols? {
        return try {
            val resolvedSymbols = symbols ?: run {
                Diagnostics.log("[FeedAdHook] skipped: scan symbols unavailable")
                return null
            }
            val templateKeyMethodName = resolvedSymbols[FeedContract.feedTemplateKeyMethod]?.takeIf { it.isNotBlank() } ?: run {
                Diagnostics.log("[FeedAdHook] skipped: feedTemplateKeyMethod missing")
                return null
            }
            val templateKeyMethod = FeedTargetRestoration.templateKey(cl, templateKeyMethodName) ?: run {
                Diagnostics.log("[FeedAdHook] skipped: template interface unavailable or ambiguous")
                return null
            }
            val templateAdapterClass = ScanReflection.safeFindClass(StableTiebaHookPoints.TEMPLATE_ADAPTER_CLASS, cl) ?: run {
                Diagnostics.log("[FeedAdHook] class NOT FOUND: ${StableTiebaHookPoints.TEMPLATE_ADAPTER_CLASS}")
                return null
            }
            val setListMethod = findFeedListMethod(templateAdapterClass, StableTiebaHookPoints.METHOD_SET_LIST) ?: run {
                Diagnostics.log(
                    "[FeedAdHook] method NOT FOUND: " +
                        "${StableTiebaHookPoints.TEMPLATE_ADAPTER_CLASS}.${StableTiebaHookPoints.METHOD_SET_LIST}(List)",
                )
                return null
            }

            val loadMoreMethod = resolveFeedLoadMoreMethod(cl, resolvedSymbols)
            val customPostAdapterClass = if (includeCustomPostFilter) {
                FeedTargetRestoration.customPostAdapter(cl, resolvedSymbols[feedCustomPostAdapterClass])
            } else null
            val forumAdapterClass = if (includeCustomPostFilter) {
                FeedTargetRestoration.customPostAdapter(
                    cl, resolvedSymbols[feedCustomPostForumAdapterClass], StableTiebaHookPoints.FORUM_TEMPLATE_ADAPTER_CLASS,
                )
            } else null
            val forumTabBundle = if (forumAdapterClass != null) {
                ForumTabBundleSymbolScanner.restore(cl, resolvedSymbols[feedForumTabBundleSpec]).also {
                    if (it == null) {
                        Diagnostics.log("[CustomPostCardBlockHook] forum scope skipped: forum tab bundle chain unavailable")
                    }
                }
            } else null
            val customPostForumAdapterClass = forumAdapterClass?.takeIf { forumTabBundle != null }
            val forumTabIdReader: ((Any) -> Int?)? = forumTabBundle?.let { bundle ->
                { adapter -> bundle.readTabId(adapter) }
            }
            val customPostFilter = if (customPostAdapterClass != null || customPostForumAdapterClass != null) {
                runCatching { resolveCustomPostCardFilterSymbols(cl, resolvedSymbols, templateKeyMethod) }
                    .onFailure { Diagnostics.log("[CustomPostCardBlockHook] targets invalid: ${it.message}") }
                    .getOrNull().also {
                        if (it == null) Diagnostics.log("[CustomPostCardBlockHook] skipped: custom targets unavailable; ad targets retained")
                    }
            } else {
                null
            }
            FeedAdSymbols(
                setListMethod = setListMethod,
                loadMoreMethod = loadMoreMethod,
                templateKeyMethod = templateKeyMethod,
                customPostFilter = customPostFilter,
                customPostAdapterClass = customPostAdapterClass,
                customPostForumAdapterClass = customPostForumAdapterClass,
                forumTabIdReader = forumTabIdReader,
            )
        } catch (t: Throwable) {
            Diagnostics.log("[FeedAdHook] symbol resolve FAILED: ${t.message}")
            Diagnostics.log(t)
            null
        }
    }

    fun resolveFeedInfoLogSymbols(
        cl: ClassLoader,
        symbols: HookSymbols?,
    ): FeedInfoLogSymbols? {
        return try {
            val resolvedSymbols = symbols ?: run {
                Diagnostics.log("[FeedInfoLogHook] skipped: scan symbols unavailable")
                return null
            }
            val bindMethodName = resolvedSymbols[FeedContract.feedCardBindMethod]?.takeIf { it.isNotBlank() } ?: run {
                Diagnostics.log("[FeedInfoLogHook] skipped: feedCardBindMethod missing")
                return null
            }
            val bindMethodSpec = resolvedSymbols[FeedContract.feedCardBindMethodSpec]?.takeIf { it.isNotBlank() } ?: run {
                Diagnostics.log("[FeedInfoLogHook] skipped: feedCardBindMethodSpec missing")
                return null
            }
            val feedCardViewClass = ScanReflection.safeFindClass(StableTiebaHookPoints.FEED_CARD_VIEW_CLASS, cl) ?: run {
                Diagnostics.log(
                    "[FeedInfoLogHook] skipped: class not found: " +
                        StableTiebaHookPoints.FEED_CARD_VIEW_CLASS,
                )
                return null
            }
            val bindMethod = resolveMethodByCachedSpec(feedCardViewClass, bindMethodSpec, bindMethodName) ?: run {
                Diagnostics.log(
                    "[FeedInfoLogHook] skipped: method not found: " +
                        "${StableTiebaHookPoints.FEED_CARD_VIEW_CLASS}.$bindMethodSpec",
                )
                return null
            }
            bindMethod.isAccessible = true
            val templateKeyMethod = FeedTargetRestoration.templateKey(cl, resolvedSymbols[FeedContract.feedTemplateKeyMethod])
            val schema = FeedInfoLogSchema.from(bindMethod, templateKeyMethod)
            schema.discoveryError?.let { error ->
                Diagnostics.log("[FeedInfoLogHook] schema discovery partial: $error")
            }
            FeedInfoLogSymbols(
                bindMethod = bindMethod,
                schema = schema,
            )
        } catch (t: Throwable) {
            Diagnostics.log("[FeedInfoLogHook] symbol resolve FAILED: ${t.message}")
            Diagnostics.log(t)
            null
        }
    }

    private fun resolveFeedLoadMoreMethod(cl: ClassLoader, symbols: HookSymbols): Method? {
        val methodName = symbols[FeedContract.feedTemplateLoadMoreMethod]?.takeIf { it.isNotBlank() } ?: run {
            Diagnostics.log("[FeedAdHook] FeedTemplateAdapter loadMore skipped: scan symbol missing")
            return null
        }
        val adapterClass = ScanReflection.safeFindClass(StableTiebaHookPoints.FEED_TEMPLATE_ADAPTER_CLASS, cl) ?: run {
            Diagnostics.log("[FeedAdHook] class NOT FOUND: ${StableTiebaHookPoints.FEED_TEMPLATE_ADAPTER_CLASS}")
            return null
        }
        return findFeedListMethod(adapterClass, methodName) ?: run {
            Diagnostics.log(
                "[FeedAdHook] method NOT FOUND: " +
                    "${StableTiebaHookPoints.FEED_TEMPLATE_ADAPTER_CLASS}.$methodName(List)",
            )
            null
        }
    }

    private fun findFeedListMethod(clazz: Class<*>, methodName: String): Method? {
        return try {
            clazz.getDeclaredMethod(methodName, List::class.java).takeIf { method ->
                !Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE
            }?.apply { isAccessible = true }
        } catch (_: NoSuchMethodException) {
            null
        }
    }

    private fun resolveCustomPostCardFilterSymbols(cl: ClassLoader, symbols: HookSymbols, templateKey: Method): CustomPostCardFilterSymbols? {
        val templatePayloadMethodName = symbols[FeedContract.feedTemplatePayloadMethod]?.takeIf { it.isNotBlank() } ?: run {
            Diagnostics.log("[CustomPostCardBlockHook] SKIP: feedTemplatePayloadMethod missing")
            return null
        }
        val dataListFieldName = symbols[FeedContract.feedCardDataListField]?.takeIf { it.isNotBlank() } ?: run {
            Diagnostics.log("[CustomPostCardBlockHook] SKIP: feedCardDataListField missing")
            return null
        }
        val payload = FeedTargetRestoration.payload(templateKey, templatePayloadMethodName) ?: return null
        val dataList = FeedTargetRestoration.cardList(cl, symbols[feedCardBindMethodSpec], dataListFieldName) ?: return null
        val recommend = FeedTargetRestoration.recommendData(
            cl, symbols[feedRecommendCardNestedDataMethod], symbols[feedRecommendCardNestedDataListField],
        )
        return CustomPostCardFilterSymbols(
            dataListField = dataList,
            templateKeyMethod = templateKey,
            templatePayloadMethod = payload,
            headParamsField = FeedTargetRestoration.headParams(cl, symbols[feedHeadParamsField]),
            recommendNestedDataMethod = recommend?.first,
            recommendNestedDataListField = recommend?.second,
            schemaGetter = FeedCardSchemaSymbolScanner.restore(cl, symbols[FeedContract.feedCardBindMethodSpec], symbols[FeedContract.feedCardSchemaGetterSpec]),
        )
    }

    fun templateAdapterCapability(symbols: HookSymbols): HookFeatureStatus =
        statusFromMissing(templateKey.missing(symbols), loadMore.missing(symbols))

    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> = linkedMapOf(
        HookFeatureKey.ENABLE_CUSTOM_POST_FILTER to combineSubFeatureStatuses(
            listOf(customScope, forumScope).map { scope ->
                statusFromMissing((customRequired + scope).missing(symbols), customOptional.missing(symbols))
            },
        ),
        HookFeatureKey.BLOCK_AD_FEED to combineSubFeatureStatuses(
            listOf(templateAdapterCapability(symbols), BannerAdContract.pathStatus(symbols)),
        ),
    )

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add(
            "FeedAdHook.TemplateKey",
            "Feed item.${symbols[FeedContract.feedTemplateKeyMethod]}()",
            templateKey.checks(symbols),
        )
        add(
            "CustomPostCardBlockHook.Payload",
            "Feed item.${symbols[FeedContract.feedTemplatePayloadMethod]}()",
            payload.checks(symbols),
        )
        add(
            "FeedAdHook.LoadMore",
            "com.baidu.tieba.feed.list.FeedTemplateAdapter.${symbols[FeedContract.feedTemplateLoadMoreMethod]}(List)",
            loadMore.checks(symbols),
        )
        add(
            "CustomPostCardBlockHook.Scope",
            "Home adapter ${symbols[feedCustomPostAdapterClass]}",
            customScope.checks(symbols),
        )
        add(
            "CustomPostCardBlockHook.ForumScope",
            "Forum adapter ${symbols[feedCustomPostForumAdapterClass]} [tab=${symbols[feedForumTabBundleSpec]}]",
            forumScope.checks(symbols),
        )
        add(
            "CustomPostCardBlockHook",
            "Home ${symbols[feedCustomPostAdapterClass]} / Forum ${symbols[feedCustomPostForumAdapterClass]}: setList / FeedTemplateAdapter.${symbols[FeedContract.feedTemplateLoadMoreMethod]}",
            customRequired.checks(symbols) + ("customPostAdapterScope" to (customScope.missing(symbols).isEmpty() || forumScope.missing(symbols).isEmpty())),
        )
        add(
            "CustomPostCardBlockHook.HeadParams",
            "Feed head params.${symbols[FeedContract.feedHeadParamsField]}",
            headParams.checks(symbols),
        )
        add(
            "CustomPostCardBlockHook.TopicSchema",
            "Card schema getter ${symbols[FeedContract.feedCardSchemaGetterSpec]}",
            topicSchema.checks(symbols),
        )
        add(
            "CustomPostCardBlockHook.RecommendCard",
            "RecommendCardUiState.${symbols[FeedContract.feedRecommendCardNestedDataMethod]}()[NestedData.${symbols[FeedContract.feedRecommendCardNestedDataListField]}]",
            recommendCard.checks(symbols),
        )
        add(
            "FeedInfoLogHook.Bind",
            "${StableTiebaHookPoints.FEED_CARD_VIEW_CLASS}.${symbols[FeedContract.feedCardBindMethodSpec]}",
            listOf(FeedContract.feedCardBindMethodSpec.check(symbols)),
        )
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("FeedInfoLogHook.Bind", false, listOf(HookFeatureKey.DETAILED_LOGGING)),
        PointOwner("FeedAdHook.TemplateKey", false, listOf(HookFeatureKey.BLOCK_AD_FEED, HookFeatureKey.ENABLE_CUSTOM_POST_FILTER)),
        PointOwner("FeedAdHook.LoadMore", false, listOf(HookFeatureKey.BLOCK_AD_FEED, HookFeatureKey.ENABLE_CUSTOM_POST_FILTER)),
        PointOwner("CustomPostCardBlockHook", true, listOf(HookFeatureKey.ENABLE_CUSTOM_POST_FILTER)),
    )

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        if (!symbols[feedCustomPostAdapterClass].isNullOrBlank() &&
            FeedTargetRestoration.customPostAdapter(cl, symbols[feedCustomPostAdapterClass]) == null) return false
        if (!symbols[feedCustomPostForumAdapterClass].isNullOrBlank() &&
            FeedTargetRestoration.customPostAdapter(
                cl, symbols[feedCustomPostForumAdapterClass], StableTiebaHookPoints.FORUM_TEMPLATE_ADAPTER_CLASS,
            ) == null) return false
        if (!ForumTabBundleSymbolScanner.isCacheValid(cl, symbols[feedForumTabBundleSpec])) return false
        if (!symbols[feedTemplateKeyMethod].isNullOrBlank()) {
            val key = FeedTargetRestoration.templateKey(cl, symbols[feedTemplateKeyMethod]) ?: return false
            if (!symbols[feedTemplatePayloadMethod].isNullOrBlank() &&
                FeedTargetRestoration.payload(key, symbols[feedTemplatePayloadMethod]) == null) return false
        }
        if (!symbols[feedCardDataListField].isNullOrBlank() &&
            FeedTargetRestoration.cardList(cl, symbols[feedCardBindMethodSpec], symbols[feedCardDataListField]) == null) return false
        if (!symbols[feedHeadParamsField].isNullOrBlank() &&
            FeedTargetRestoration.headParams(cl, symbols[feedHeadParamsField]) == null) return false
        if (!symbols[feedRecommendCardNestedDataMethod].isNullOrBlank() && !symbols[feedRecommendCardNestedDataListField].isNullOrBlank() &&
            FeedTargetRestoration.recommendData(cl, symbols[feedRecommendCardNestedDataMethod], symbols[feedRecommendCardNestedDataListField]) == null) return false
        if (!FeedCardSchemaSymbolScanner.isCacheValid(cl, symbols[FeedContract.feedCardBindMethodSpec], symbols[FeedContract.feedCardSchemaGetterSpec])) return false
        return true
    }
}
