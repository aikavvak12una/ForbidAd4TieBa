package com.forbidad4tieba.hook.feature.web

import android.webkit.WebView
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.PbDoubleClickLikeSymbols
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method

object PbDisableDoubleClickLikeHook {
    private const val TAG = "[PbDisableDoubleClickLikeHook]"
    private const val PB_PAGE_PATH = "/mo/q/hybrid-main-pb/pb"

    private const val BLOCK_DOUBLE_CLICK_JS = """
        (function () {
          var key = '__tbhook_disable_pb_double_click_like_v1';
          if (window[key]) return true;
          window[key] = true;
          document.addEventListener('dblclick', function (event) {
            var target = event && event.target;
            if (!target || typeof target.closest !== 'function') return;
            if (!target.closest('.pb-page-container')) return;
            event.preventDefault();
            event.stopImmediatePropagation();
          }, true);
          return true;
        })();
    """

    private val installedMethods = OwnedHookSet<Method, XposedInterface.HookHandle> { it.unhook() }

    internal fun hook(targets: PbDoubleClickLikeSymbols) {
        if (!ConfigManager.snapshot().isPbDoubleClickLikeDisabled) {
            XposedCompat.log("$TAG skipped: config disabled")
            return
        }
        val mod = XposedCompat.module ?: return
        var installed = 0
        installed += installVoidMethods(mod, targets.nativeDoubleClickMethods, "native")
        installed += installVoidMethods(mod, targets.legacyCommentDoubleClickMethods, "legacyComment")
        installed += installBooleanMethods(mod, targets.pageBrowserDoubleClickMethods, "pageBrowserComment")
        installed += installBooleanMethods(mod, targets.pageBrowserImageDoubleClickMethods, "pageBrowserImage")
        targets.webPageFinishedMethod?.let { method ->
            installed += installWebHook(mod, method, "webPageFinished") { chain ->
                if (!isPbFirstFloorWebUrl(chain.args[2] as? String)) return@installWebHook null
                chain.args[1] as? WebView
            }
        }
        // A pooled document can finish loading before PB registers its page-finished listener.
        targets.webListenerBinding?.let { binding ->
            installed += installWebHook(mod, binding.setListener, "webListener") { chain ->
                if (!binding.listenerClass.isInstance(chain.args[0])) return@installWebHook null
                val webView = binding.getInnerWebView.invoke(chain.thisObject) as? WebView
                webView?.takeIf { isPbFirstFloorWebUrl(it.url) }
            }
        }
        if (installed > 0) {
            XposedCompat.log("$TAG hooks INSTALLED: $installed")
        } else {
            XposedCompat.log("$TAG skipped: no hook handles installed")
        }
    }

    private fun installVoidMethods(
        mod: io.github.libxposed.api.XposedModule,
        methods: List<Method>,
        group: String,
    ): Int {
        var installed = 0
        for (method in methods) {
            try {
                if (installedMethods.contains(method)) continue
                installedMethods.install(method) {
                    RuntimeHooks.builder(mod, method, "PbDisableDoubleClickLikeHook", "hook:$group").intercept { chain ->
                        if (ConfigManager.snapshot().isPbDoubleClickLikeDisabled) null else chain.proceed()
                    }
                }
                installed++
            } catch (t: Throwable) {
                XposedCompat.log("$TAG $group hook FAILED: ${method.declaringClass.name}.${method.name}: ${t.message}")
            }
        }
        return installed
    }

    private fun installBooleanMethods(
        mod: io.github.libxposed.api.XposedModule,
        methods: List<Method>,
        group: String,
    ): Int {
        var installed = 0
        for (method in methods) {
            try {
                if (installedMethods.contains(method)) continue
                installedMethods.install(method) {
                    RuntimeHooks.builder(mod, method, "PbDisableDoubleClickLikeHook", "hook:$group").intercept { chain ->
                        if (ConfigManager.snapshot().isPbDoubleClickLikeDisabled) false else chain.proceed()
                    }
                }
                installed++
            } catch (t: Throwable) {
                XposedCompat.log("$TAG $group hook FAILED: ${method.declaringClass.name}.${method.name}: ${t.message}")
            }
        }
        return installed
    }

    internal fun isPbFirstFloorWebUrl(url: String?): Boolean =
        isWebPageUrl(url, PB_PAGE_PATH, alternatePath = "$PB_PAGE_PATH/hybrid")

    private fun installWebHook(
        mod: io.github.libxposed.api.XposedModule,
        method: Method,
        group: String,
        firstFloor: (XposedInterface.Chain) -> WebView?,
    ): Int {
        if (installedMethods.contains(method)) return 0
        return try {
            installedMethods.install(method) {
                RuntimeHooks.builder(mod, method, "PbDisableDoubleClickLikeHook", "hook:$group").intercept { chain ->
                    val result = chain.proceed()
                    if (!ConfigManager.snapshot().isPbDoubleClickLikeDisabled) return@intercept result
                    runCatching {
                        firstFloor(chain)?.evaluateJavascript(BLOCK_DOUBLE_CLICK_JS, null)
                    }.onFailure { failure -> XposedCompat.logD { "$TAG $group injection skipped: ${failure.message}" } }
                    result
                }
            }
            1
        } catch (t: Throwable) {
            XposedCompat.log("$TAG $group hook FAILED: ${t.message}")
            0
        }
    }
}
