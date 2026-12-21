package com.forbidad4tieba.hook.symbol.contract

import android.view.MotionEvent
import android.webkit.WebView
import com.forbidad4tieba.hook.contracts.Diagnostics
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.symbol.contract.CacheTargetValidation.isGetInnerWebViewMethod
import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import com.forbidad4tieba.hook.symbol.model.HookFeatureState
import com.forbidad4tieba.hook.symbol.model.HookFeatureStatus
import com.forbidad4tieba.hook.symbol.model.HookSymbols
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.PbDoubleClickLikeSymbols
import com.forbidad4tieba.hook.symbol.model.PbWebListenerBinding
import com.forbidad4tieba.hook.symbol.scan.PbDoubleClickLikeSymbolScanner
import com.forbidad4tieba.hook.symbol.scan.ScanReflection
import com.forbidad4tieba.hook.symbol.status.HookPointStatus
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Owns the cached descriptors for every PB double-click like path. */
object PbDoubleClickLikeContract : SymbolContract("PbDoubleClickLike") {
    val pbDoubleClickNativeMethods = texts("pbDoubleClickNativeMethods")
    val pbDoubleClickLegacyMethods = texts("pbDoubleClickLegacyMethods")
    val pbDoubleClickPageBrowserMethods = texts("pbDoubleClickPageBrowserMethods")
    val pbDoubleClickPageBrowserImageMethods = texts("pbDoubleClickPageBrowserImageMethods")
    val pbDoubleClickWebPageFinishedClass = text("pbDoubleClickWebPageFinishedClass")
    val pbDoubleClickWebPageFinishedMethod = text("pbDoubleClickWebPageFinishedMethod")
    val pbDoubleClickWebListenerClass = text("pbDoubleClickWebListenerClass")

    internal override fun scan(scan: SymbolScanContext, output: HookSymbolsBuilder) = with(scan) {
        runScanInto("PbDisableDoubleClickLikeHook", output) { staged ->
            PbDoubleClickLikeSymbolScanner.scan(context, cl, logger, staged)
        }
    }

    fun resolvePbDoubleClickLikeSymbols(
        cl: ClassLoader,
        symbols: HookSymbols?,
    ): PbDoubleClickLikeSymbols? {
        val resolvedSymbols = symbols ?: run {
            Diagnostics.log("[PbDisableDoubleClickLikeHook] skipped: scan symbols unavailable")
            return null
        }
        return try {
            val native = resolveSpecs(
                cl,
                resolvedSymbols[PbDoubleClickLikeContract.pbDoubleClickNativeMethods].orEmpty(),
                returnType = Void.TYPE,
                parameterTypes = arrayOf(
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                ),
            ) ?: error("native double-click descriptors did not restore")
            val legacy = resolveSpecs(
                cl,
                resolvedSymbols[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods].orEmpty(),
                returnType = Void.TYPE,
                parameterTypes = arrayOf(android.view.View::class.java),
            ) ?: error("legacy comment double-click descriptors did not restore")
            val pageBrowser = resolveSpecs(
                cl,
                resolvedSymbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods].orEmpty(),
                returnType = Boolean::class.javaPrimitiveType,
                parameterTypes = arrayOf(MotionEvent::class.java),
            ) ?: error("page-browser double-click descriptors did not restore")
            val pageBrowserImage = resolveSpecs(
                cl,
                resolvedSymbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods].orEmpty(),
                returnType = Boolean::class.javaPrimitiveType,
                parameterTypes = arrayOf(android.view.View::class.java, MotionEvent::class.java),
            ) ?: error("page-browser image double-click descriptors did not restore")
            val hasWebPageFinishedSymbols =
                !resolvedSymbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass].isNullOrBlank() ||
                    !resolvedSymbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod].isNullOrBlank()
            val webPageFinished = resolveWebPageFinished(cl, resolvedSymbols)
            if (hasWebPageFinishedSymbols && webPageFinished == null) {
                error("web page-finished method descriptor did not restore")
            }
            val webListenerBinding = resolvedSymbols[pbDoubleClickWebListenerClass]?.let { listenerName ->
                check(webPageFinished != null) { "PB listener missing its page-finished target" }
                resolveWebListenerBinding(cl, listenerName) ?: error("PB listener binding did not restore")
            }
            if (
                native.isEmpty() &&
                legacy.isEmpty() &&
                pageBrowser.isEmpty() &&
                pageBrowserImage.isEmpty() &&
                webPageFinished == null
            ) {
                Diagnostics.log("[PbDisableDoubleClickLikeHook] skipped: no restored hook targets")
                return null
            }
            PbDoubleClickLikeSymbols(
                nativeDoubleClickMethods = native,
                legacyCommentDoubleClickMethods = legacy,
                pageBrowserDoubleClickMethods = pageBrowser,
                pageBrowserImageDoubleClickMethods = pageBrowserImage,
                webPageFinishedMethod = webPageFinished,
                webListenerBinding = webListenerBinding,
            )
        } catch (t: Throwable) {
            Diagnostics.log("[PbDisableDoubleClickLikeHook] symbol resolve FAILED: ${t.message}")
            Diagnostics.log(t)
            null
        }
    }

    private fun resolveSpecs(
        cl: ClassLoader,
        specs: List<String>,
        returnType: Class<*>?,
        parameterTypes: Array<Class<*>?>,
    ): List<Method>? {
        val restored = ArrayList<Method>(specs.size)
        for (encoded in specs) {
            val (ownerName, methodName) = PbDoubleClickLikeSymbolScanner.decode(encoded) ?: return null
            val owner = ScanReflection.safeFindClass(ownerName, cl) ?: return null
            val method = owner.declaredMethods.singleOrNull { method ->
                !Modifier.isAbstract(method.modifiers) &&
                    method.name == methodName &&
                    (returnType == null || method.returnType == returnType) &&
                    method.parameterTypes.contentEquals(parameterTypes)
            } ?: return null
            method.isAccessible = true
            restored += method
        }
        return restored.distinctBy { it.declaringClass.name + "#" + it.name + it.parameterTypes.joinToString() }
    }

    private fun resolveWebPageFinished(cl: ClassLoader, symbols: HookSymbols): Method? {
        val ownerName = symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass]
            ?.takeIf { it.isNotBlank() } ?: return null
        val methodName = symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod]
            ?.takeIf { it.isNotBlank() } ?: return null
        val owner = ScanReflection.safeFindClass(ownerName, cl) ?: return null
        return owner.declaredMethods.singleOrNull { method ->
            Modifier.isStatic(method.modifiers) &&
                method.name == methodName &&
                method.returnType == Void.TYPE &&
                method.parameterTypes.size == 3 &&
                method.parameterTypes[0] == owner &&
                WebView::class.java.isAssignableFrom(method.parameterTypes[1]) &&
                method.parameterTypes[2] == String::class.java
        }?.apply { isAccessible = true }
    }

    internal fun resolveWebListenerBinding(cl: ClassLoader, listenerName: String): PbWebListenerBinding? {
        val listener = ScanReflection.safeFindClass(listenerName, cl) ?: return null
        val capturesFirstFloor = listener.declaredFields.any { field ->
            !Modifier.isStatic(field.modifiers) && field.type.name == StableTiebaHookPoints.PB_COMMON_WEB_VIEW_CLASS
        }
        if (!capturesFirstFloor) return null
        val wrapper = ScanReflection.safeFindClass(StableTiebaHookPoints.TB_WEB_VIEW_CLASS, cl) ?: return null
        val methods = wrapper.declaredMethods
        val setter = methods.singleOrNull { method ->
            method.name == "setOnPageFinishedListener" && !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) && method.returnType == Void.TYPE &&
                method.parameterTypes.singleOrNull()?.let { it.isInterface && it.isAssignableFrom(listener) } == true
        } ?: return null
        val getter = methods.singleOrNull { method ->
            method.name == "getInnerWebView" && !Modifier.isAbstract(method.modifiers) && isGetInnerWebViewMethod(method)
        } ?: return null
        getter.isAccessible = true
        return PbWebListenerBinding(listener, setter, getter)
    }

    internal override fun capabilities(symbols: HookSymbols): Map<String, HookFeatureStatus> {
        val missing = ArrayList<String>(6)
        val nativeReady = !symbols[PbDoubleClickLikeContract.pbDoubleClickNativeMethods].isNullOrEmpty()
        val legacyReady = !symbols[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods].isNullOrEmpty()
        val pageBrowserMethods = symbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods].orEmpty()
        val pageBrowserReady = pageBrowserMethods.isNotEmpty()
        val pageBrowserComplete = hasCompletePageBrowserCoverage(pageBrowserMethods)
        val pageBrowserImageMethods = symbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods].orEmpty()
        val pageBrowserImageReady = pageBrowserImageMethods.isNotEmpty()
        val pageBrowserImageComplete = hasCompletePageBrowserImageCoverage(pageBrowserImageMethods)
        val webReady =
            !symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass].isNullOrBlank() &&
                !symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod].isNullOrBlank()
        if (!nativeReady) missing += "nativeDoubleClickMethods"
        if (!legacyReady) missing += "legacyCommentDoubleClickMethods"
        if (!pageBrowserComplete) missing += "pageBrowserDoubleClickMethods"
        if (!pageBrowserImageComplete) missing += "pageBrowserImageDoubleClickMethods"
        if (!webReady) missing += "webPageFinishedMethod"
        if (symbols[pbDoubleClickWebListenerClass].isNullOrBlank()) missing += "webListenerBinding"
        val readyCount = listOf(nativeReady, legacyReady, pageBrowserReady, pageBrowserImageReady, webReady).count { it }
        val status = when {
            readyCount == 0 -> HookFeatureStatus(HookFeatureState.DISABLED, missingCritical = missing)
            missing.isEmpty() -> HookFeatureStatus(HookFeatureState.FULL)
            else -> HookFeatureStatus(HookFeatureState.PARTIAL, missingOptional = missing)
        }
        return mapOf(HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE to status)
    }

    internal override fun points(symbols: HookSymbols): List<HookPointStatus> = SymbolPointCollector().apply {
        add(
            "PbDisableDoubleClickLikeHook.Native",
            symbols[PbDoubleClickLikeContract.pbDoubleClickNativeMethods]?.joinToString(";").orEmpty(),
            listOf("pbDoubleClickNativeMethods" to !symbols[PbDoubleClickLikeContract.pbDoubleClickNativeMethods].isNullOrEmpty()),
        )
        add(
            "PbDisableDoubleClickLikeHook.LegacyComment",
            symbols[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods]?.joinToString(";").orEmpty(),
            listOf("pbDoubleClickLegacyMethods" to !symbols[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods].isNullOrEmpty()),
        )
        add(
            "PbDisableDoubleClickLikeHook.PageBrowserComment",
            symbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods]?.joinToString(";").orEmpty(),
            listOf(
                "pbDoubleClickPageBrowserMethods" to (
                    hasCompletePageBrowserCoverage(
                        symbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods].orEmpty(),
                    )
                    ),
            ),
        )
        add(
            "PbDisableDoubleClickLikeHook.PageBrowserImage",
            symbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods]?.joinToString(";").orEmpty(),
            listOf(
                "pbDoubleClickPageBrowserImageMethods" to (
                    hasCompletePageBrowserImageCoverage(
                        symbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods].orEmpty(),
                    )
                    ),
            ),
        )
        add(
            "PbDisableDoubleClickLikeHook.WebPageFinished",
            "${symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass]}.${symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod]}",
            listOf(
                "pbDoubleClickWebPageFinishedClass" to
                    !symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass].isNullOrBlank(),
                "pbDoubleClickWebPageFinishedMethod" to
                    !symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod].isNullOrBlank(),
            ),
        )
        add(
            "PbDisableDoubleClickLikeHook.WebListener",
            symbols[pbDoubleClickWebListenerClass].orEmpty(),
            listOf("pbDoubleClickWebListenerClass" to !symbols[pbDoubleClickWebListenerClass].isNullOrBlank()),
        )
    }.build()

    internal override val pointOwners = listOf(
        PointOwner("PbDisableDoubleClickLikeHook.", true, listOf(HookFeatureKey.DISABLE_PB_DOUBLE_CLICK_LIKE)),
    )

    private fun hasCompletePageBrowserCoverage(methods: List<String>): Boolean {
        val expectedOwners = StableTiebaHookPoints.PB_PAGE_BROWSER_DOUBLE_CLICK_OWNERS.toSet()
        if (methods.size != expectedOwners.size) return false
        val matchedOwners = methods.mapNotNull { encoded ->
            val declaringClass = PbDoubleClickLikeSymbolScanner.decode(encoded)?.first ?: return@mapNotNull null
            expectedOwners.singleOrNull { owner -> isOwnedByClass(declaringClass, owner) }
        }
        return matchedOwners.size == methods.size && matchedOwners.toSet() == expectedOwners
    }

    private fun hasCompletePageBrowserImageCoverage(methods: List<String>): Boolean {
        if (methods.size != 1) return false
        val declaringClass = PbDoubleClickLikeSymbolScanner.decode(methods.single())?.first ?: return false
        return isOwnedByClass(declaringClass, StableTiebaHookPoints.PB_COMMENT_FLOOR_CONTENT_VIEW_CLASS)
    }

    private fun isOwnedByClass(declaringClass: String, ownerClass: String): Boolean {
        return declaringClass == ownerClass || declaringClass.startsWith("$ownerClass$")
    }

    internal override fun isCacheValid(symbols: HookSymbols, cl: ClassLoader): Boolean {
        val hasSymbols =
            !symbols[PbDoubleClickLikeContract.pbDoubleClickNativeMethods].isNullOrEmpty() ||
                !symbols[PbDoubleClickLikeContract.pbDoubleClickLegacyMethods].isNullOrEmpty() ||
                !symbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserMethods].isNullOrEmpty() ||
                !symbols[PbDoubleClickLikeContract.pbDoubleClickPageBrowserImageMethods].isNullOrEmpty() ||
                symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedClass] != null ||
                symbols[PbDoubleClickLikeContract.pbDoubleClickWebPageFinishedMethod] != null ||
                symbols[pbDoubleClickWebListenerClass] != null
        if (!hasSymbols) return true
        return resolvePbDoubleClickLikeSymbols(cl, symbols) != null
    }
}
