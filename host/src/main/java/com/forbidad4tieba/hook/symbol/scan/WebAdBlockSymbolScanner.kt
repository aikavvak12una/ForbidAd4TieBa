package com.forbidad4tieba.hook.symbol.scan

import com.forbidad4tieba.hook.contracts.Diagnostics
import android.webkit.WebView
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.diagnostic.HookSymbolScanDiagnostics
import com.forbidad4tieba.hook.symbol.contract.HomeSidebarContract
import com.forbidad4tieba.hook.symbol.contract.MineTabWebContract
import com.forbidad4tieba.hook.symbol.model.HookSymbolsBuilder
import com.forbidad4tieba.hook.symbol.model.ScanLogger
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object WebAdBlockSymbolScanner {
    fun scanMineTab(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val tbWebViewClass = ScanReflection.safeFindClass(StableTiebaHookPoints.TB_WEB_VIEW_CLASS, cl) ?: run {
            log(logger, "mineTabWebBlock: class not found: ${StableTiebaHookPoints.TB_WEB_VIEW_CLASS}")
            return
        }
        val loadUrlMethod = findMethodInHierarchy(
            "MineTabWebBlockHook.LoadUrl",
            tbWebViewClass,
            "loadUrl",
            logger,
            ::isStringLoadUrlMethod,
        )
        val getUrlMethod = findMethodInHierarchy(
            "MineTabWebBlockHook.GetUrl",
            tbWebViewClass,
            "getUrl",
            logger,
            ::isGetUrlMethod,
        )
        val getInnerWebViewMethod = findMethodInHierarchy(
            "MineTabWebBlockHook.GetInnerWebView",
            tbWebViewClass,
            "getInnerWebView",
            logger,
            ::isGetInnerWebViewMethod,
        )
        log(
            logger,
            "mineTabWebBlock matched: ${tbWebViewClass.name}.{" +
                listOfNotNull(loadUrlMethod?.name, getUrlMethod?.name, getInnerWebViewMethod?.name)
                    .joinToString(",").ifBlank { "-" } +
                "}",
        )
        output[MineTabWebContract.mineTabWebViewClass] = tbWebViewClass.name
        output[MineTabWebContract.mineTabWebLoadUrlMethod] = loadUrlMethod?.name
        output[MineTabWebContract.mineTabWebGetUrlMethod] = getUrlMethod?.name
        output[MineTabWebContract.mineTabWebGetInnerWebViewMethod] = getInnerWebViewMethod?.name
    }

    fun scanHomeSideBar(cl: ClassLoader, logger: ScanLogger?, output: HookSymbolsBuilder) {
        val sideBarWebViewClass = ScanReflection.safeFindClass(
            StableTiebaHookPoints.HOME_SIDE_BAR_WEB_VIEW_CLASS,
            cl,
        ) ?: run {
            log(
                logger,
                "homeSideBarWebBlock: class not found: " +
                    StableTiebaHookPoints.HOME_SIDE_BAR_WEB_VIEW_CLASS,
            )
            return
        }
        output[HomeSidebarContract.homeSideBarWebViewClass] = sideBarWebViewClass.name
        val tbWebViewClass = ScanReflection.safeFindClass(StableTiebaHookPoints.TB_WEB_VIEW_CLASS, cl) ?: run {
            log(logger, "homeSideBarWebBlock: class not found: ${StableTiebaHookPoints.TB_WEB_VIEW_CLASS}")
            return
        }
        val getWebViewMethod = findMethodInHierarchy(
            "HomeSideBarWebBlockHook.GetWebView",
            sideBarWebViewClass,
            "getWebView",
            logger,
        ) { method ->
            !Modifier.isStatic(method.modifiers) &&
                method.parameterTypes.isEmpty() &&
                tbWebViewClass.isAssignableFrom(method.returnType)
        }
        val getUrlMethod = findMethodInHierarchy(
            "HomeSideBarWebBlockHook.GetUrl",
            tbWebViewClass,
            "getUrl",
            logger,
            ::isGetUrlMethod,
        )
        val getInnerWebViewMethod = findMethodInHierarchy(
            "HomeSideBarWebBlockHook.GetInnerWebView",
            tbWebViewClass,
            "getInnerWebView",
            logger,
            ::isGetInnerWebViewMethod,
        )
        val loadUrlMethods = scanDeclaredMethods("HomeSideBarWebBlockHook.LoadUrl", sideBarWebViewClass, logger)
            .orEmpty()
            .asSequence()
            .filter(::isStringLoadUrlMethod)
            .map { it.name }
            .distinct()
            .sorted()
            .toList()
        if (loadUrlMethods.isEmpty()) {
            log(logger, "homeSideBarWebBlock: load url methods not found")
        } else {
            log(logger, "homeSideBarWebBlock load methods: ${loadUrlMethods.joinToString(";")}")
        }
        output[HomeSidebarContract.homeSideBarTbWebViewClass] = tbWebViewClass.name
        output[HomeSidebarContract.homeSideBarWebGetWebViewMethod] = getWebViewMethod?.name
        output[HomeSidebarContract.homeSideBarWebGetUrlMethod] = getUrlMethod?.name
        output[HomeSidebarContract.homeSideBarWebGetInnerWebViewMethod] = getInnerWebViewMethod?.name
        output[HomeSidebarContract.homeSideBarWebLoadUrlMethods] = loadUrlMethods.takeIf { it.isNotEmpty() }
    }

    private fun findMethodInHierarchy(
        tag: String,
        clazz: Class<*>,
        methodName: String,
        logger: ScanLogger?,
        predicate: (Method) -> Boolean,
    ): Method? {
        val methods = scanInstanceMethods(tag, clazz, logger).orEmpty()
        val matches = methods.filter { it.name == methodName && predicate(it) }
        return selectUniqueScanCandidate(tag, matches, logger, ::describeMethodShape)
    }

    private fun isStringLoadUrlMethod(method: Method): Boolean {
        return !Modifier.isStatic(method.modifiers) &&
            method.returnType == Void.TYPE &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0] == String::class.java
    }

    private fun isGetUrlMethod(method: Method): Boolean {
        return !Modifier.isStatic(method.modifiers) &&
            method.returnType == String::class.java &&
            method.parameterTypes.isEmpty()
    }

    private fun isGetInnerWebViewMethod(method: Method): Boolean {
        return !Modifier.isStatic(method.modifiers) &&
            WebView::class.java.isAssignableFrom(method.returnType) &&
            method.parameterTypes.isEmpty()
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
