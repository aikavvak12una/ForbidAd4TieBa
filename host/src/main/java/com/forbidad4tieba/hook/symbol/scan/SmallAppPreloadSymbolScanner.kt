package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.symbol.contract.SmallAppPreloadTarget
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Modifier

internal object SmallAppPreloadSymbolScanner {
    internal const val BASE_HELPER_CLASS = "com.baidu.tieba.browser.webview.preload.PreLoadBaseWebViewHelper"
    internal const val COMMON_HELPER_CLASS = "com.baidu.tieba.browser.webview.preload.CommonPreLoadWebViewHelper"
    private const val PRELOAD_SKIP_LOG = "PreLoadBaseWebView preLoadImpl 跳过：enable=false pageId="
    private const val FILL_POOL_LOG = "PreLoadBaseWebView 缓存池填充新WebView poolSize:"

    fun scan(cl: ClassLoader, logger: ScanLogger?): String? {
        val baseMethods = ScanDexQueries.methods(BASE_HELPER_CLASS, logger)
        val preLoadImpl = uniqueSemanticCandidate(
            "SmallAppPreload.PreLoadImpl",
            baseMethods.filter {
                !Modifier.isStatic(it.modifiers) &&
                    !Modifier.isAbstract(it.modifiers) &&
                    it.returnTypeName == "void" &&
                    it.paramTypeNames.isEmpty() &&
                    PRELOAD_SKIP_LOG in it.usingStrings
            },
            logger,
        ) ?: return null

        val fillPool = uniqueSemanticCandidate(
            "SmallAppPreload.CommonPoolFill",
            baseMethods.filter { method ->
                isPoolFill(method.modifiers, method.returnTypeName, method.paramTypeNames.size) &&
                    FILL_POOL_LOG in method.usingStrings &&
                    preLoadImpl.invokes.any { it.descriptor == method.descriptor }
            },
            logger,
        ) ?: return null

        val descriptor = "$BASE_HELPER_CLASS#${fillPool.methodName}"
        restore(cl, descriptor)
        return descriptor
    }

    fun restore(
        cl: ClassLoader,
        descriptor: String,
        baseClassName: String = BASE_HELPER_CLASS,
        commonClassName: String = COMMON_HELPER_CLASS,
    ): SmallAppPreloadTarget {
        val parts = descriptor.split('#')
        require(parts.size == 2 && parts[0] == baseClassName && parts[1].isNotBlank()) {
            "Invalid small app preload descriptor"
        }
        val baseClass = Class.forName(baseClassName, false, cl)
        val commonClass = Class.forName(commonClassName, false, cl)
        check(commonClass != baseClass && baseClass.isAssignableFrom(commonClass) && !Modifier.isAbstract(commonClass.modifiers)) {
            "Unexpected common preload helper: $commonClassName"
        }
        val fillPool = baseClass.declaredMethods.singleOrNull {
            it.name == parts[1] && isPoolFill(it.modifiers, it.returnType.name, it.parameterCount)
        } ?: error("Invalid small app preload target: $descriptor")
        return SmallAppPreloadTarget(fillPool, commonClass)
    }

    private fun isPoolFill(modifiers: Int, returnType: String, parameterCount: Int): Boolean =
        !Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers) && returnType == "boolean" && parameterCount == 0
}
