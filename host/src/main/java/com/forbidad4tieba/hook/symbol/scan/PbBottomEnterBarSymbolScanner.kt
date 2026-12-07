package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.contracts.Diagnostics
import android.view.View
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.contract.PbBottomBannerContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object PbBottomEnterBarSymbolScanner {
    fun scan(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        scanBottomEnterBarView(cl, logger, output)
        scanEnterFrsAnimationTip(cl, logger, output)
        scanHotTopicGuide(cl, logger, output)
    }

    private fun scanBottomEnterBarView(
        cl: ClassLoader,
        logger: ScanLogger?,
        output: HookSymbolsBuilder,
    ) {
        val clazz = ScanReflection.safeFindClass(StableTiebaHookPoints.PB_BOTTOM_ENTER_BAR_VIEW_CLASS, cl) ?: run {
            log(
                logger,
                "pbBottomEnterBar.bottomEnterBarView: class not found: " +
                    StableTiebaHookPoints.PB_BOTTOM_ENTER_BAR_VIEW_CLASS,
            )
            return
        }
        output[PbBottomBannerContract.pbBottomEnterBarViewClass] = clazz.name
        output[PbBottomBannerContract.pbBottomEnterBarConstructorCount] =
            constructorCount("PbBottomEnterBarHook.BottomEnterBarView", clazz, logger)
        val methods = declaredMethods("PbBottomEnterBarHook.BottomEnterBarView", clazz, logger) ?: return
        val refreshSpecs = methods
            .asSequence()
            .filter(::isBottomEnterBarRefreshMethod)
            .map(::toMethodSpec)
            .distinct()
            .sorted()
            .toList()
        if (refreshSpecs.isEmpty()) {
            log(logger, "pbBottomEnterBar.bottomEnterBarView: refresh methods not found")
        } else {
            log(logger, "pbBottomEnterBar.bottomEnterBarView refresh methods: ${refreshSpecs.joinToString(";")}")
            output[PbBottomBannerContract.pbBottomEnterBarRefreshMethodSpecs] = refreshSpecs
        }
    }

    private fun scanEnterFrsAnimationTip(
        cl: ClassLoader,
        logger: ScanLogger?,
        output: HookSymbolsBuilder,
    ) {
        val clazz = ScanReflection.safeFindClass(StableTiebaHookPoints.TB_ANIMATION_TIP_VIEW_CLASS, cl) ?: run {
            log(
                logger,
                "pbBottomEnterBar.animationTip: class not found: " +
                    StableTiebaHookPoints.TB_ANIMATION_TIP_VIEW_CLASS,
            )
            return
        }
        val callerClasses = listOf(
            StableTiebaHookPoints.PB_VIEW_UTIL_KT_CLASS,
            StableTiebaHookPoints.SPRITE_ANIMATION_TIP_MANAGER_CLASS,
        ).filter { className ->
            ScanReflection.safeFindClass(className, cl) != null
        }
        if (callerClasses.size < 2) {
            log(
                logger,
                "pbBottomEnterBar.animationTip caller classes: " +
                    callerClasses.joinToString(";").ifBlank { "-" },
            )
        }
        output[PbBottomBannerContract.pbEnterFrsAnimationTipViewClass] = clazz.name
        output[PbBottomBannerContract.pbEnterFrsAnimationTipConstructorCount] =
            constructorCount("PbBottomEnterBarHook.AnimationTip", clazz, logger)
        output[PbBottomBannerContract.pbEnterFrsAnimationTipCallerClasses] = callerClasses.takeIf { it.isNotEmpty() }
    }

    private fun scanHotTopicGuide(
        cl: ClassLoader,
        logger: ScanLogger?,
        output: HookSymbolsBuilder,
    ) {
        val clazz = ScanReflection.safeFindClass(StableTiebaHookPoints.PB_HOT_TOPIC_GUIDE_VIEW_CLASS, cl) ?: run {
            log(
                logger,
                "pbBottomEnterBar.hotTopicGuide: class not found: " +
                    StableTiebaHookPoints.PB_HOT_TOPIC_GUIDE_VIEW_CLASS,
            )
            return
        }
        val methods = declaredMethods("PbBottomEnterBarHook.HotTopicGuide", clazz, logger) ?: return
        val totalViewMethod = scanHotTopicGuideTotalViewMethod(clazz, methods, logger)
        output[PbBottomBannerContract.pbHotTopicGuideTotalViewMethod] = totalViewMethod
        output[PbBottomBannerContract.pbHotTopicGuideRefreshMethodSpecs] =
            scanHotTopicGuideRefreshMethodSpecs(methods, totalViewMethod, logger).takeIf { it.isNotEmpty() }
    }

    private fun scanHotTopicGuideTotalViewMethod(
        clazz: Class<*>,
        methods: List<Method>,
        logger: ScanLogger?,
    ): String? {
        val candidates = methods.filter(::isHotTopicGuideTotalViewMethod)
        val method = candidates.singleOrNull() ?: run {
            log(
                logger,
                "pbBottomEnterBar.hotTopicGuide: total view method candidates=" +
                    candidates.joinToString(",") { describeMethodShape(it) }.ifBlank { "-" },
            )
            return null
        }
        log(logger, "pbBottomEnterBar.hotTopicGuide matched: ${clazz.name}.${method.name}")
        return method.name
    }

    private fun scanHotTopicGuideRefreshMethodSpecs(
        methods: List<Method>,
        rootGetter: String?,
        logger: ScanLogger?,
    ): List<String> {
        if (rootGetter == null) return emptyList()
        val specs = selectHotTopicRefreshMethods(methods, logger) { method ->
            val dex = ScanDexQueries.method(method, logger) ?: return@selectHotTopicRefreshMethods false
            dex.calls(method.declaringClass.name, rootGetter) &&
                if (method.returnType == Void.TYPE && method.parameterCount == 0) {
                    dex.calls("com.baidu.tbadk.core.util.SkinManager", "setBackgroundResource")
                } else {
                    dex.calls(View::class.java.name, "setVisibility")
                }
        }
            .asSequence()
            .map(::toRefreshMethodSpec)
            .distinct()
            .sorted()
            .toList()
        if (specs.isEmpty()) {
            log(logger, "pbBottomEnterBar.hotTopicGuide: refresh methods not found")
        } else {
            log(logger, "pbBottomEnterBar.hotTopicGuide refresh methods: ${specs.joinToString(";")}")
        }
        return specs
    }

    internal fun selectHotTopicRefreshMethods(
        methods: List<Method>,
        logger: ScanLogger?,
        hasEvidence: (Method) -> Boolean,
    ): List<Method> {
        val candidates = methods.filter { isHotTopicGuideRefreshMethod(it) && hasEvidence(it) }
        val binding = uniqueSemanticCandidate("PbHotTopic.Binding", candidates.filter {
            it.returnType == Boolean::class.javaPrimitiveType
        }, logger) ?: return emptyList()
        val skin = uniqueSemanticCandidate("PbHotTopic.Skin", candidates.filter {
            it.returnType == Void.TYPE && it.parameterCount == 0
        }, logger) ?: return emptyList()
        val visibility = uniqueSemanticCandidate("PbHotTopic.Visibility", candidates.filter {
            it.parameterCount == 1
        }, logger) ?: return emptyList()
        return listOf(binding, skin, visibility)
    }

    private fun isHotTopicGuideTotalViewMethod(method: Method): Boolean {
        return !Modifier.isStatic(method.modifiers) &&
            method.parameterTypes.isEmpty() &&
            method.returnType == View::class.java
    }

    private fun isHotTopicGuideRefreshMethod(method: Method): Boolean {
        if (Modifier.isStatic(method.modifiers)) return false
        val params = method.parameterTypes
        return (params.isEmpty() && method.returnType in listOf(Void.TYPE, Boolean::class.javaPrimitiveType)) ||
            (method.returnType == Void.TYPE && params.size == 1 && params[0] == Int::class.javaPrimitiveType)
    }

    private fun isBottomEnterBarRefreshMethod(method: Method): Boolean {
        if (Modifier.isStatic(method.modifiers)) return false
        if (method.returnType != Void.TYPE) return false
        val params = method.parameterTypes
        return (method.name == "setData" && params.size == 1) ||
            (method.name == "onChangeSkinType" && params.isEmpty())
    }

    private fun toRefreshMethodSpec(method: Method): String {
        return toMethodSpec(method)
    }

    private fun toMethodSpec(method: Method): String {
        return method.name + "|" + method.parameterTypes.joinToString(",") { it.name }
    }

    private fun declaredMethods(tag: String, clazz: Class<*>, logger: ScanLogger?): List<Method>? {
        return scanSubStep("$tag.Methods", logger, null) {
            clazz.declaredMethods.toList()
        }
    }

    private fun constructorCount(tag: String, clazz: Class<*>, logger: ScanLogger?): Int? {
        return scanSubStep("$tag.Constructors", logger, null) {
            clazz.declaredConstructors.size
        }
    }

    private fun describeMethodShape(method: Method): String {
        val params = method.parameterTypes.joinToString(",") { it.name.substringAfterLast('.') }
        val ret = method.returnType.name.substringAfterLast('.')
        return "${method.name}($params):$ret"
    }

    private fun log(logger: ScanLogger?, line: String) {
        HookSymbolScanDiagnostics.log(logger, line)
    }
}
