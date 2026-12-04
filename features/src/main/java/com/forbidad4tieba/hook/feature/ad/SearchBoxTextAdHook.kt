package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.symbol.model.SearchBoxTextAdSymbols
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.XposedCompat
import java.util.Collections
import java.util.WeakHashMap

/**
 * Blocks rotating ad text in the home personalized search box.
 *
 * The hook marks home search boxes during header initialization, then replaces their hint list with
 * an empty list at runtime.
 */
object SearchBoxTextAdHook {
    @Volatile
    private var hooked = false
    @Volatile
    private var hooking = false
    private val homeSearchBoxes = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())

    internal fun hook(targets: SearchBoxTextAdSymbols) {
        if (!tryBeginHook()) return

        var success = false
        try {
            val mod = XposedCompat.module ?: return

            installHomeSearchBoxMarker(mod, targets)
            RuntimeHooks.builder(mod, targets.setHintMethod, "SearchBoxTextAdHook", "hook:targets.setHintMethod").intercept { chain ->
                if (!ConfigManager.snapshot().isSearchBoxTextAdBlockEnabled) return@intercept chain.proceed()

                if (!isHomeSearchBox(chain.thisObject)) return@intercept chain.proceed()

                val original = chain.args.getOrNull(0) as? List<*>
                val originalSize = original?.size ?: 0
                val result = chain.proceed(arrayOf<Any?>(emptyList<String>(), false))

                if (originalSize > 0) {
                    BlockCountStats.recordAdOnce(original, originalSize)
                    XposedCompat.logD {
                        "[SearchBoxTextAdHook] blocked home search hint list: $originalSize -> 0"
                    }
                }
                result
            }
            success = true
            XposedCompat.log(
                "[SearchBoxTextAdHook] hook INSTALLED: " +
                    "${targets.setHintMethod.declaringClass.name}.${targets.setHintMethod.name} " +
                    "owner=${targets.ownerInitMethod.declaringClass.name}.${targets.ownerInitMethod.name}",
            )
        } catch (t: Throwable) {
            XposedCompat.log("[SearchBoxTextAdHook] hook FAILED: ${t.message}")
            XposedCompat.log(t)
        } finally {
            finishHook(success)
        }
    }

    private fun installHomeSearchBoxMarker(
        mod: io.github.libxposed.api.XposedModule,
        targets: SearchBoxTextAdSymbols,
    ) {
        RuntimeHooks.builder(mod, targets.ownerInitMethod, "SearchBoxTextAdHook", "installHomeSearchBoxMarker:targets.ownerInitMethod").intercept { chain ->
            val result = chain.proceed()
            val searchBox = runCatching { targets.ownerGetterMethod.invoke(chain.thisObject) }.getOrNull()
            rememberHomeSearchBox(searchBox)
            result
        }
    }

    private fun rememberHomeSearchBox(searchBox: Any?) {
        if (searchBox != null) homeSearchBoxes[searchBox] = true
    }

    private fun isHomeSearchBox(searchBox: Any?): Boolean {
        return searchBox != null && homeSearchBoxes.containsKey(searchBox)
    }

    private fun tryBeginHook(): Boolean {
        synchronized(this) {
            if (hooked || hooking) return false
            hooking = true
            return true
        }
    }

    private fun finishHook(success: Boolean) {
        synchronized(this) {
            hooking = false
            if (success) hooked = true
        }
    }
}
