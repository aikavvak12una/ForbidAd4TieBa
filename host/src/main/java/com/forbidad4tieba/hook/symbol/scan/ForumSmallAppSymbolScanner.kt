package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import org.json.JSONObject
import org.luckypray.dexkit.result.FieldUsingType
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object ForumSmallAppSymbolScanner {
    internal const val TB_WEB_VIEW_CLASS = "com.baidu.tieba.browser.TbWebView"
    private const val GUIDE_TO_STRING_ANCHOR = "AiChatroomGuideInfoData(guideType="
    private const val AI_APP_CATEGORY = "ai_app"
    private const val GUIDE_EVENT_FID = "fid"
    private const val GUIDE_EVENT_TYPE = "type"
    private const val FRS_DATA_RESULT_FAST = "frsPage.dataResultFast"
    private const val FRS_DATA_RESULT_SLOW = "frsPage.dataResultSlow"

    data class NavPath(
        val guideClass: Class<*>,
        val isAiAppMethod: Method,
        val hasGuideMethod: Method,
        val guideCategoryField: Field,
    )

    data class CardPath(
        val fastDispatchMethod: Method?,
        val slowDispatchMethod: Method?,
    )

    data class ScanPath(
        val nav: NavPath?,
        val card: CardPath?,
    )

    fun scan(cl: ClassLoader, logger: ScanLogger?): ScanPath {
        val nav = scanSubStep("ForumSmallApp.Nav", logger, null) { scanNav(cl, logger) }
        val card = scanSubStep("ForumSmallApp.Card", logger, null) { scanCard(cl, logger) }
        return ScanPath(nav = nav, card = card)
    }

    private fun scanNav(cl: ClassLoader, logger: ScanLogger?): NavPath? {
        val guideClassName = uniqueSemanticCandidate(
            "ForumSmallApp.GuideClass",
            ScanDexQueries.classesUsingStrings(logger, GUIDE_TO_STRING_ANCHOR),
            logger,
        ) ?: return null
        val methods = ScanDexQueries.methods(guideClassName, logger)
        val isAiApp = uniqueSemanticCandidate(
            "ForumSmallApp.IsAiApp",
            methods.filter {
                isInstanceBooleanGetter(it.modifiers, it.returnTypeName, it.paramTypeNames) &&
                    AI_APP_CATEGORY in it.usingStrings
            },
            logger,
        ) ?: return null
        val hasGuide = uniqueSemanticCandidate(
            "ForumSmallApp.HasGuide",
            methods.filter {
                isInstanceBooleanGetter(it.modifiers, it.returnTypeName, it.paramTypeNames) &&
                    it.methodName != isAiApp.methodName &&
                    it.calls(guideClassName, isAiApp.methodName)
            },
            logger,
        ) ?: return null
        val initCategory = uniqueSemanticCandidate(
            "ForumSmallApp.InitCategory",
            methods.filter {
                !Modifier.isStatic(it.modifiers) &&
                    !Modifier.isAbstract(it.modifiers) &&
                    it.returnTypeName == "void" &&
                    it.paramTypeNames == listOf(String::class.java.name, String::class.java.name) &&
                    GUIDE_EVENT_FID in it.usingStrings &&
                    GUIDE_EVENT_TYPE in it.usingStrings
            },
            logger,
        ) ?: return null
        val writtenFields = initCategory
            .instanceFields(guideClassName, String::class.java.name, FieldUsingType.Write)
            .map { it.fieldName }
            .toSet()
        val categoryField = uniqueSemanticCandidate(
            "ForumSmallApp.CategoryField",
            isAiApp.instanceFields(guideClassName, String::class.java.name, FieldUsingType.Read)
                .filter { it.fieldName in writtenFields },
            logger,
        ) ?: return null
        val restored = restoreNav(
            cl = cl,
            guideClassName = guideClassName,
            isAiAppMethodName = isAiApp.methodName,
            hasGuideMethodName = hasGuide.methodName,
            guideCategoryFieldName = categoryField.fieldName,
        ) ?: return null
        HookSymbolScanDiagnostics.log(
            logger,
            "forumPageAd.smallAppNav: ${restored.guideClass.name}.${restored.isAiAppMethod.name}/${restored.hasGuideMethod.name}[${restored.guideCategoryField.name}]",
        )
        return restored
    }

    private fun scanCard(cl: ClassLoader, logger: ScanLogger?): CardPath? {
        val fast = scanCardDispatch("ForumSmallApp.CardFast", FRS_DATA_RESULT_FAST, cl, logger)
        val slow = scanCardDispatch("ForumSmallApp.CardSlow", FRS_DATA_RESULT_SLOW, cl, logger)
        if (fast == null && slow == null) return null
        HookSymbolScanDiagnostics.log(
            logger,
            "forumPageAd.smallAppCard: fast=${fast?.let(::descriptorOf) ?: "-"} slow=${slow?.let(::descriptorOf) ?: "-"}",
        )
        return CardPath(fastDispatchMethod = fast, slowDispatchMethod = slow)
    }

    private fun scanCardDispatch(
        tag: String,
        eventName: String,
        cl: ClassLoader,
        logger: ScanLogger?,
    ): Method? {
        val methods = ScanDexQueries.classesUsingStrings(logger, eventName)
            .flatMap { ScanDexQueries.methods(it, logger) }
        val candidate = uniqueSemanticCandidate(
            tag,
            methods.filter {
                isCardDispatchShape(it.modifiers, it.returnTypeName, it.paramTypeNames, TB_WEB_VIEW_CLASS) &&
                    eventName in it.usingStrings
            },
            logger,
        ) ?: return null
        return restoreCardDispatch(cl, "${candidate.declaredClassName}#${candidate.methodName}")
    }

    fun descriptorOf(method: Method): String = "${method.declaringClass.name}#${method.name}"

    fun restoreNav(
        cl: ClassLoader,
        guideClassName: String?,
        isAiAppMethodName: String?,
        hasGuideMethodName: String?,
        guideCategoryFieldName: String?,
    ): NavPath? {
        val className = guideClassName?.takeIf { it.isNotBlank() } ?: return null
        val isAiAppName = isAiAppMethodName?.takeIf { it.isNotBlank() } ?: return null
        val hasGuideName = hasGuideMethodName?.takeIf { it.isNotBlank() } ?: return null
        val categoryName = guideCategoryFieldName?.takeIf { it.isNotBlank() } ?: return null
        if (isAiAppName == hasGuideName) return null
        val guideClass = ScanReflection.safeFindClass(className, cl) ?: return null
        val isAiAppMethod = guideClass.declaredMethods.singleOrNull {
            it.name == isAiAppName && isInstanceBooleanGetter(
                it.modifiers,
                it.returnType.name,
                it.parameterTypes.map { type -> type.name },
            )
        }?.apply { isAccessible = true } ?: return null
        val hasGuideMethod = guideClass.declaredMethods.singleOrNull {
            it.name == hasGuideName && isInstanceBooleanGetter(
                it.modifiers,
                it.returnType.name,
                it.parameterTypes.map { type -> type.name },
            )
        }?.apply { isAccessible = true } ?: return null
        val categoryField = guideClass.declaredFields.singleOrNull {
            it.name == categoryName && !Modifier.isStatic(it.modifiers) && it.type == String::class.java
        }?.apply { isAccessible = true } ?: return null
        return NavPath(
            guideClass = guideClass,
            isAiAppMethod = isAiAppMethod,
            hasGuideMethod = hasGuideMethod,
            guideCategoryField = categoryField,
        )
    }

    fun restoreCardDispatch(
        cl: ClassLoader,
        descriptor: String?,
        tbWebViewClassName: String = TB_WEB_VIEW_CLASS,
    ): Method? {
        val normalized = descriptor?.takeIf { it.isNotBlank() } ?: return null
        val parts = normalized.split('#')
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
        val ownerClass = ScanReflection.safeFindClass(parts[0], cl) ?: return null
        val webViewClass = ScanReflection.safeFindClass(tbWebViewClassName, cl) ?: return null
        return ownerClass.declaredMethods.singleOrNull {
            it.name == parts[1] &&
                Modifier.isStatic(it.modifiers) &&
                !Modifier.isAbstract(it.modifiers) &&
                it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(
                    arrayOf(webViewClass, Int::class.javaPrimitiveType, JSONObject::class.java),
                )
        }?.apply { isAccessible = true }
    }

    private fun isInstanceBooleanGetter(modifiers: Int, returnType: String, params: List<String>): Boolean =
        !Modifier.isStatic(modifiers) && !Modifier.isAbstract(modifiers) && returnType == "boolean" && params.isEmpty()

    private fun isCardDispatchShape(
        modifiers: Int,
        returnType: String,
        params: List<String>,
        tbWebViewClassName: String,
    ): Boolean =
        Modifier.isStatic(modifiers) &&
            !Modifier.isAbstract(modifiers) &&
            returnType == "void" &&
            params == listOf(tbWebViewClassName, "int", JSONObject::class.java.name)
}
