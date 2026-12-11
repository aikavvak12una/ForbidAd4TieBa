package com.forbidad4tieba.hook.symbol.scan

import android.content.Context
import android.util.AttributeSet
import android.view.View
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.model.LzlFontScaleTargets
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object LzlFontScaleSymbolScanner {
    const val TB_CONFIG_CLASS = "com.baidu.tbadk.TbConfig"
    const val TB_RICH_TEXT_VIEW_CLASS = "com.baidu.tbadk.widget.richText.TbRichTextView"
    const val SUB_USE_CASE_CLASS = "com.baidu.tieba.pb.pagebrowser.comment.domain.sub.SubUseCaseKt"
    const val SUB_FLOOR_FULL_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.comment.floor.sub.subfloor.CommentFloorSubFloorFullView"
    const val SUB_FLOOR_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.comment.floor.sub.subfloor.CommentFloorSubFloorView"
    const val FLOW_SUB_EXPAND_VIEW_CLASS =
        "com.baidu.tieba.pb.pagebrowser.comment.floor.flowsub.view.CommentFlowFloorSubExpandView"

    val SHARED_CONFIG_GETTERS = listOf(
        "getContentSize",
        "getEmotionContentSize",
        "getContentLineSpace",
    )

    val LZL_CONFIG_GETTERS = listOf(
        "getContentSizeOfLzl",
        "getOutterSubpbContentSize",
        "getOutSubPbContentSizeOpt",
        "getTestContentSizeOfLzl",
        "getEmotionContentSizeOfLzl",
        "getContentLineSpaceOfLzl",
    )

    val LZL_VIEW_CLASSES = listOf(
        SUB_FLOOR_FULL_VIEW_CLASS,
        SUB_FLOOR_VIEW_CLASS,
        FLOW_SUB_EXPAND_VIEW_CLASS,
    )

    data class ScanResult(
        val tbConfigClass: String? = null,
        val fullViewBindMethod: String? = null,
        val oldViewBindMethod: String? = null,
        val subUseCaseOldSizeMethod: String? = null,
        val subUseCaseNewSizeMethod: String? = null,
        val subPbItemHolderClass: String? = null,
    )

    fun scan(cl: ClassLoader, logger: ScanLogger?): ScanResult =
        ScanDexQueries.query("LzlFontScale", logger) { bridge ->
            val hasCore = runCatching {
                resolveTbConfigGetters(cl)
                resolveRichTextViewClass(cl)
                resolveViewConstructors(cl)
            }.onFailure {
                HookSymbolScanDiagnostics.log(logger, "LzlFontScale core verify failed: ${it.message}")
            }.isSuccess
            if (!hasCore) return@query ScanResult()

            val fullViewMethods = bridge.getClassData(SUB_FLOOR_FULL_VIEW_CLASS)?.methods.orEmpty()
            val fullViewBind = uniqueSemanticCandidate(
                "LzlFontScale.FullViewBind",
                fullViewMethods.filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.returnTypeName == "void" &&
                        method.paramTypeNames.size == 1 &&
                        method.calls(TB_CONFIG_CLASS, "getContentSize") &&
                        method.calls(TB_RICH_TEXT_VIEW_CLASS, "setTextSize")
                },
                logger,
            )?.methodName

            val oldViewMethods = bridge.getClassData(SUB_FLOOR_VIEW_CLASS)?.methods.orEmpty()
            val oldViewBind = uniqueSemanticCandidate(
                "LzlFontScale.OldViewBind",
                oldViewMethods.filter { method ->
                    !Modifier.isStatic(method.modifiers) &&
                        method.returnTypeName == "void" &&
                        method.paramTypeNames.size == 1 &&
                        method.calls(TB_CONFIG_CLASS, "getContentSize") &&
                        method.calls(TB_CONFIG_CLASS, "getOutterSubpbContentSize")
                },
                logger,
            )?.methodName

            val subUseCaseMethods = bridge.getClassData(SUB_USE_CASE_CLASS)?.methods.orEmpty()
            val subUseCaseOld = uniqueSemanticCandidate(
                "LzlFontScale.SubUseCaseOldSize",
                subUseCaseMethods.filter { method ->
                    Modifier.isStatic(method.modifiers) &&
                        method.paramTypeNames.isEmpty() &&
                        method.returnTypeName == "float" &&
                        method.calls(TB_CONFIG_CLASS, "getContentSize") &&
                        method.calls(TB_CONFIG_CLASS, "getOutterSubpbContentSize")
                },
                logger,
            )?.methodName

            val subUseCaseNew = uniqueSemanticCandidate(
                "LzlFontScale.SubUseCaseNewSize",
                subUseCaseMethods.filter { method ->
                    Modifier.isStatic(method.modifiers) &&
                        method.paramTypeNames.isEmpty() &&
                        method.returnTypeName == "float" &&
                        method.calls(TB_CONFIG_CLASS, "getContentSize") &&
                        !method.calls(TB_CONFIG_CLASS, "getOutterSubpbContentSize")
                },
                logger,
            )?.methodName

            val lzlSizeGetter = bridge.getClassData(TB_CONFIG_CLASS)?.methods?.singleOrNull {
                it.methodName == "getContentSizeOfLzl" &&
                    Modifier.isStatic(it.modifiers) &&
                    it.paramTypeNames.isEmpty() &&
                    it.returnTypeName == "int"
            }
            val holderCandidates = lzlSizeGetter?.callers.orEmpty()
                .map { it.declaredClassName }
                .distinct()
                .filter { className ->
                    val cls = bridge.getClassData(className) ?: return@filter false
                    cls.methods.any { m ->
                        m.methodName == "<init>" &&
                            m.paramTypeNames == listOf(Context::class.java.name, View::class.java.name)
                    }
                }
            val subPbItemHolder = uniqueSemanticCandidate(
                "LzlFontScale.SubPbItemHolder",
                holderCandidates,
                logger,
            )

            ScanResult(
                tbConfigClass = TB_CONFIG_CLASS,
                fullViewBindMethod = fullViewBind,
                oldViewBindMethod = oldViewBind,
                subUseCaseOldSizeMethod = subUseCaseOld,
                subUseCaseNewSizeMethod = subUseCaseNew,
                subPbItemHolderClass = subPbItemHolder,
            )
        } ?: ScanResult()

    fun restore(
        cl: ClassLoader,
        tbConfigClass: String,
        fullViewBindMethod: String,
        oldViewBindMethod: String,
        subUseCaseOldSizeMethod: String,
        subUseCaseNewSizeMethod: String,
        subPbItemHolderClass: String?,
    ): LzlFontScaleTargets {
        require(tbConfigClass == TB_CONFIG_CLASS) { "Unexpected TbConfig class: $tbConfigClass" }
        val (sharedGetters, lzlGetters) = resolveTbConfigGetters(cl)
        val richTextViewClass = resolveRichTextViewClass(cl)
        val viewConstructors = resolveViewConstructors(cl)
        val fullBind = restoreSingleArgVoidMethod(cl, SUB_FLOOR_FULL_VIEW_CLASS, fullViewBindMethod)
        val oldBind = restoreSingleArgVoidMethod(cl, SUB_FLOOR_VIEW_CLASS, oldViewBindMethod)
        val useCaseOld = restoreStaticFloatGetter(cl, SUB_USE_CASE_CLASS, subUseCaseOldSizeMethod)
        val useCaseNew = restoreStaticFloatGetter(cl, SUB_USE_CASE_CLASS, subUseCaseNewSizeMethod)
        require(useCaseOld != useCaseNew) { "Duplicate SubUseCase size targets" }
        val holderCtor = subPbItemHolderClass?.takeIf { it.isNotBlank() }?.let {
            restoreHolderConstructor(cl, it)
        }
        return LzlFontScaleTargets(
            sharedConfigGetters = sharedGetters,
            lzlConfigGetters = lzlGetters,
            lzlContextMethods = listOf(fullBind, oldBind, useCaseOld, useCaseNew),
            lzlViewConstructors = viewConstructors,
            subPbItemHolderConstructor = holderCtor,
            richTextViewClass = richTextViewClass,
        )
    }

    internal fun resolveTbConfigGetters(cl: ClassLoader): Pair<List<Method>, List<Method>> {
        val tbConfig = Class.forName(TB_CONFIG_CLASS, false, cl)
        val shared = SHARED_CONFIG_GETTERS.map { name -> restoreStaticIntGetter(tbConfig, name) }
        val lzl = LZL_CONFIG_GETTERS.map { name -> restoreStaticIntGetter(tbConfig, name) }
        return shared to lzl
    }

    internal fun resolveRichTextViewClass(cl: ClassLoader): Class<*> =
        Class.forName(TB_RICH_TEXT_VIEW_CLASS, false, cl)

    internal fun resolveViewConstructors(cl: ClassLoader): List<Constructor<*>> =
        LZL_VIEW_CLASSES.map { className ->
            val cls = Class.forName(className, false, cl)
            require(View::class.java.isAssignableFrom(cls)) { "Not a View subclass: $className" }
            cls.getDeclaredConstructor(Context::class.java, AttributeSet::class.java).apply {
                isAccessible = true
            }
        }

    internal fun restoreHolderConstructor(cl: ClassLoader, className: String): Constructor<*> {
        val cls = Class.forName(className, false, cl)
        return cls.getDeclaredConstructor(Context::class.java, View::class.java).apply {
            isAccessible = true
        }
    }

    private fun restoreStaticIntGetter(owner: Class<*>, name: String): Method =
        owner.getDeclaredMethod(name).apply {
            require(
                Modifier.isPublic(modifiers) &&
                    Modifier.isStatic(modifiers) &&
                    parameterTypes.isEmpty() &&
                    returnType == Int::class.javaPrimitiveType,
            ) { "Invalid TbConfig int getter: ${owner.name}.$name" }
            isAccessible = true
        }

    private fun restoreSingleArgVoidMethod(cl: ClassLoader, className: String, methodName: String): Method {
        val owner = Class.forName(className, false, cl)
        val matches = owner.declaredMethods.filter { candidate ->
            !Modifier.isStatic(candidate.modifiers) &&
                candidate.name == methodName &&
                candidate.returnType == Void.TYPE &&
                candidate.parameterTypes.size == 1
        }
        require(matches.size == 1) { "Expected unique 1-arg void method $className.$methodName, found ${matches.size}" }
        return matches[0].apply { isAccessible = true }
    }

    private fun restoreStaticFloatGetter(cl: ClassLoader, className: String, methodName: String): Method {
        val owner = Class.forName(className, false, cl)
        return owner.getDeclaredMethod(methodName).apply {
            require(
                Modifier.isStatic(modifiers) &&
                    parameterTypes.isEmpty() &&
                    returnType == Float::class.javaPrimitiveType,
            ) { "Invalid static float getter: $className.$methodName" }
            isAccessible = true
        }
    }
}
