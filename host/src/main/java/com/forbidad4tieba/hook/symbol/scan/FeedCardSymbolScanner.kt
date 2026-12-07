package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.contract.FeedContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Method

internal object FeedCardSymbolScanner {
    fun scanBind(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val match = ScanReflection.runRules(cl, listOf(FeedCardBindRule()), logger, "feedCardBind") ?: return
        val bindMethod = resolveBindMethod(cl, match.methodName, logger)
        output[FeedContract.feedCardBindMethod] = match.methodName
        output[FeedContract.feedCardBindMethodSpec] = bindMethod?.let(::encodeMethodSpec)
        output[FeedContract.feedCardDataListField] = bindMethod?.let { resolveDataListField(it, logger) }
    }

    fun scanHeadParams(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val match = ScanReflection.runRules(cl, listOf(FeedHeadParamsFieldRule()), logger, "feedHeadParams") ?: return
        output[FeedContract.feedHeadParamsField] = match.fieldName
    }

    private fun resolveDataListField(bindMethod: Method, logger: ScanLogger?): String? {
        val cardDataClass = bindMethod.parameterTypes.singleOrNull() ?: return null
        val fields = scanInstanceFields("FeedCardHook.CardData", cardDataClass, logger) ?: return null
        return uniqueSemanticCandidate(
            "FeedCardHook.CardData.List", fields.filter { ScanReflection.isListType(it.type) }, logger,
        )?.name
    }

    private fun resolveBindMethod(cl: ClassLoader, bindMethodName: String, logger: ScanLogger?): Method? {
        val feedCardClass = ScanReflection.safeFindClass(StableTiebaHookPoints.FEED_CARD_VIEW_CLASS, cl)
        val feedCardMethods = feedCardClass
            ?.let { scanDeclaredMethods("FeedCardHook.FeedCardView", it, logger) }
            ?: return null
        val candidates = feedCardMethods.filter { method ->
            method.name == bindMethodName &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 1 &&
                !method.parameterTypes[0].isPrimitive
        }
        return selectUniqueScanCandidate(
            "FeedCardHook.FeedCardView.Bind",
            candidates,
            logger,
            ::describeMethodShape,
        )
    }

    private fun encodeMethodSpec(method: Method): String {
        val params = method.parameterTypes.joinToString(",") { it.name }
        return "${method.name}|${method.returnType.name}|$params"
    }

    private fun describeMethodShape(method: Method): String {
        val params = method.parameterTypes.joinToString(",") { it.name.substringAfterLast('.') }
        val ret = method.returnType.name.substringAfterLast('.')
        return "${method.name}($params):$ret"
    }
}
