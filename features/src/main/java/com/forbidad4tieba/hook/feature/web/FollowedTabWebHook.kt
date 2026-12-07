package com.forbidad4tieba.hook.feature.web

import android.webkit.WebView
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.utils.ReflectionUtils
import java.util.concurrent.ConcurrentHashMap

/**
 * 在严格范围内移除关注页导航条。
 *
 * 1. 用户启用了自定义首页顶部 tab。
 * 2. 用户启用了关注 tab。
 * 3. URL 是关注页，并带有顶部 tab 标记 `tbhook_from_home_top_tab=1`。
 */
object FollowedTabWebHook {
    private const val FOLLOWED_PAGE_PATH = "/mo/q/hybrid-usergrow-base/myfollowed/hybrid"
    private const val HOME_TOP_SCOPE_MARKER = "tbhook_from_home_top_tab=1"
    private val INJECT_DELAYS_MS = longArrayOf(80L, 260L, 900L, 1800L)

    private const val REMOVE_NAV_JS = """
        (function () {
          var rootSelector = '.my-follow-container';
          var navSelector = '.navigation.tbm-navigation.tbm-navigation-active';
          var styleId = 'tbhook_followed_hide_nav_style_v2';

          function applyStyle(el, styleMap) {
            if (!el || !el.style || !styleMap) return;
            var p = 'important';
            for (var key in styleMap) {
              if (!Object.prototype.hasOwnProperty.call(styleMap, key)) continue;
              el.style.setProperty(key, styleMap[key], p);
            }
          }

          function ensureStyle(doc) {
            if (!doc || !doc.head || doc.getElementById(styleId)) return;
            var style = doc.createElement('style');
            style.id = styleId;
            style.textContent =
              rootSelector + ' ' + navSelector + '{display:none!important;height:0!important;min-height:0!important;max-height:0!important;margin:0!important;padding:0!important;border:0!important;visibility:hidden!important;overflow:hidden!important;pointer-events:none!important;}' +
              rootSelector + '{padding-top:0!important;margin-top:0!important;}' +
              rootSelector + ' .tbm-status.status{padding-top:0!important;margin-top:0!important;top:0!important;}' +
              rootSelector + ' .thread-container{margin-top:0!important;padding-top:0!important;}';
            doc.head.appendChild(style);
          }

          function normalizeTopGap(root) {
            var status = root.querySelector('.tbm-status.status');
            applyStyle(status, {
              'padding-top': '0',
              'margin-top': '0',
              'top': '0'
            });

            var thread = root.querySelector('.thread-container');
            applyStyle(thread, {
              'margin-top': '0',
              'padding-top': '0'
            });

            // Collapse tiny virtual-list phantom spacing only.
            // These values usually come from navigation compensation.
            var phantom = root.querySelector('.render-list-phantom');
            if (phantom && phantom.style) {
              var rawHeight = (phantom.style.height || '').trim();
              if (rawHeight) {
                var numeric = parseFloat(rawHeight);
                if (!isNaN(numeric) && numeric > 0 && numeric <= 2.5) {
                  applyStyle(phantom, {
                    'height': '0',
                    'min-height': '0',
                    'margin': '0',
                    'padding': '0'
                  });
                }
              }
            }
          }

          function processDoc(doc) {
            if (!doc || !doc.querySelector) return;
            ensureStyle(doc);
            var root = doc.querySelector(rootSelector);
            if (!root) return;

            var nav = root.querySelector(navSelector);
            if (nav) {
              applyStyle(nav, {
                'display': 'none',
                'height': '0',
                'min-height': '0',
                'max-height': '0',
                'margin': '0',
                'padding': '0',
                'border': '0',
                'visibility': 'hidden',
                'overflow': 'hidden',
                'pointer-events': 'none'
              });
            }

            normalizeTopGap(root);
          }

          function run() {
            processDoc(document);
          }

          run();
          if (!window.__tbhookFollowedNavObserverV2) {
            var observer = new MutationObserver(function () { run(); });
            observer.observe(document.body || document.documentElement || document, {
              childList: true,
              subtree: true
            });
            window.__tbhookFollowedNavObserverV2 = observer;
            setTimeout(function () {
              try { observer.disconnect(); } catch (e) {}
              try { delete window.__tbhookFollowedNavObserverV2; } catch (e) {}
            }, 6000);
          }
          return true;
        })();
    """

    private val sInstalledMethodKeys = ConcurrentHashMap.newKeySet<String>()
    private val tracker = WebViewInjectionTracker<WebView>()

    fun hook(classLoader: ClassLoader) {
        val mod = XposedCompat.module ?: return
        try {
            var installedCount = 0
            for (method in collectWebViewUrlMethods(classLoader)) {
                if (!sInstalledMethodKeys.add(ReflectionUtils.methodSignature(method))) continue

                RuntimeHooks.builder(mod, method, "FollowedTabWebHook", "hook:method").intercept { chain ->
                    val webView = chain.thisObject as? WebView
                    val url = chain.args.firstOrNull() as? String
                    val enabled = webView != null && isFeatureEnabled()
                    val normalizedUrl = if (enabled) normalizeWebUrl(url) else null

                    if (webView != null && (!enabled || (normalizedUrl != null && !isScopedFollowedUrl(normalizedUrl)))) {
                        tracker.clear(webView)
                    }
                    val result = chain.proceed()
                    if (webView != null) {
                        if (!enabled) {
                            tracker.clear(webView)
                        } else if (normalizedUrl != null && isScopedFollowedUrl(normalizedUrl)) {
                            scheduleRemovalInjection(webView, normalizedUrl)
                        }
                    }
                    result
                }
                installedCount++
            }

            if (installedCount > 0) {
                XposedCompat.log("[FollowedTabWebHook] hooks INSTALLED: $installedCount")
            } else {
                XposedCompat.logW("[FollowedTabWebHook] no url hook target found")
            }
        } catch (t: Throwable) {
            XposedCompat.log("[FollowedTabWebHook] FAILED: ${t.message}")
            XposedCompat.log(t)
        }
    }

    private fun scheduleRemovalInjection(webView: WebView, triggerUrl: String) {
        if (!tracker.tryAcquireSchedule(webView, triggerUrl)) return

        val task = Runnable {
            if (!isFeatureEnabled()) {
                tracker.clear(webView)
                return@Runnable
            }
            val currentUrl = normalizeWebUrl(webView.url)
            if (currentUrl == null || !isScopedFollowedUrl(currentUrl)) {
                tracker.clear(webView)
                return@Runnable
            }
            injectRemovalJs(webView)
        }

        for (delay in INJECT_DELAYS_MS) {
            webView.postDelayed(task, delay)
        }
    }

    private fun injectRemovalJs(webView: WebView) {
        try {
            webView.evaluateJavascript(REMOVE_NAV_JS) {
                val url = normalizeWebUrl(webView.url) ?: return@evaluateJavascript
                if (tracker.tryMarkLogged(webView, url)) {
                    XposedCompat.logD { "[FollowedTabWebHook] navigation strip injected for url=$url" }
                }
            }
        } catch (t: Throwable) {
            XposedCompat.logD { "[FollowedTabWebHook] inject ignored: ${t.message}" }
        }
    }

    private fun isFeatureEnabled(): Boolean {
        val settings = ConfigManager.snapshot()
        return settings.isHomeTopTabsCustomEnabled && settings.isHomeTopTabFollowedEnabled
    }

    private fun isScopedFollowedUrl(normalizedUrl: String): Boolean {
        return isWebPageUrl(normalizedUrl, FOLLOWED_PAGE_PATH, HOME_TOP_SCOPE_MARKER)
    }
}
