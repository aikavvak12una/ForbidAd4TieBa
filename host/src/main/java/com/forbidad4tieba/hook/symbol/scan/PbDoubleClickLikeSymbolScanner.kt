package com.forbidad4tieba.hook.symbol.scan

import android.webkit.WebView
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.contract.PbDoubleClickLikeContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Modifier

internal object PbDoubleClickLikeSymbolScanner {
    private const val METHOD_SEPARATOR = "#"

    fun scan(context: android.content.Context, cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val sourcePaths = ScanDexQueries.sourcePaths(context)
        val nativeMethods = PbDoubleClickLikeDexScanner.scanNativeMethods(
            sourcePaths = sourcePaths,
            logger = logger,
        )
        output[PbDoubleClickLikeContract.pbDoubleClickNativeMethods] = nativeMethods
            .map { encode(it.ownerClassName, it.methodName) }
            .takeIf { it.isNotEmpty() }

        val legacyMethods = PbDoubleClickLikeDexScanner.scanLegacyMethods(
            sourcePaths = sourcePaths,
            logger = logger,
        )
        output[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods] = legacyMethods
            .map { encode(it.ownerClassName, it.methodName) }
            .takeIf { it.isNotEmpty() }

        output[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods] =
            PbDoubleClickLikeDexScanner.scanPageBrowserMethods(sourcePaths, logger)
                .map { encode(it.ownerClassName, it.methodName) }
                .takeIf { it.isNotEmpty() }

        output[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods] =
            PbDoubleClickLikeDexScanner.scanPageBrowserImageMethods(sourcePaths, logger)
                .map { encode(it.ownerClassName, it.methodName) }
                .takeIf { it.isNotEmpty() }

        val method = scanWebPageFinishedMethod(cl, logger) ?: return
        val listeners = PbDoubleClickLikeDexScanner.webPageFinishedListenerClasses(sourcePaths, method, logger)
        if (listeners.isEmpty()) {
            log(logger, "web page-finished method has no matching onPageFinished caller")
            return
        }
        output[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass] = method.declaringClass.name
        output[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod] = method.name

        val listener = selectUniqueScanCandidate("PbDisableDoubleClickLikeHook.WebListener", listeners, logger) { it }
            ?: return
        val binding = scanSubStep("PbDisableDoubleClickLikeHook.WebListener", logger, null) {
            PbDoubleClickLikeContract.resolveWebListenerBinding(cl, listener)
        }
        if (binding == null) {
            log(logger, "cannot bind PB page-finished listener $listener to TbWebView")
            return
        }
        output[PbDoubleClickLikeContract.pbDoubleClickWebListenerClass] = listener
    }

    private fun scanWebPageFinishedMethod(
        cl: ClassLoader,
        logger: ScanLogger?,
    ): java.lang.reflect.Method? {
        val webViewOwner = ScanReflection.safeFindClass(StableTiebaHookPoints.PB_COMMON_WEB_VIEW_CLASS, cl)
            ?: run {
                log(logger, "PB common WebView class not found")
                return null
            }
        val candidates = scanSubStep("PbDisableDoubleClickLikeHook.WebPageFinished.Methods", logger, emptyList()) {
            webViewOwner.declaredMethods.filter { method ->
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    method.parameterTypes.size == 3 &&
                    method.parameterTypes[0] == webViewOwner &&
                    WebView::class.java.isAssignableFrom(method.parameterTypes[1]) &&
                    method.parameterTypes[2] == String::class.java
            }
        }
        return when (candidates.size) {
            1 -> candidates.single()
            else -> {
                log(
                    logger,
                    "web page-finished method candidates=${candidates.joinToString { it.name }.ifBlank { "-" }}",
                )
                null
            }
        }
    }

    internal fun encode(ownerClassName: String, methodName: String): String =
        ownerClassName + METHOD_SEPARATOR + methodName

    internal fun decode(encoded: String): Pair<String, String>? {
        val separator = encoded.lastIndexOf(METHOD_SEPARATOR)
        if (separator <= 0 || separator == encoded.lastIndex) return null
        return encoded.substring(0, separator) to encoded.substring(separator + METHOD_SEPARATOR.length)
    }

    private fun log(logger: ScanLogger?, line: String) {
        logger?.log("PbDisableDoubleClickLikeHook: $line")
    }
}
