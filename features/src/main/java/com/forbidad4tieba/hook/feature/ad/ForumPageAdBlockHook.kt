package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.core.RuntimeHooks
import android.view.View
import com.forbidad4tieba.hook.InstallOutcome
import com.forbidad4tieba.hook.InstallState
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.OwnedHookSet
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.ForumPageAdBlockSymbols
import io.github.libxposed.api.XposedInterface
import org.json.JSONObject
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

object ForumPageAdBlockHook {
    private const val SMALL_APP_GUIDE_CATEGORY = "ai_app"

    private val installedMethods by lazy {
        OwnedHookSet<Method, XposedInterface.HookHandle> { it.unhook() }
    }

    private val responseErrorLogged = AtomicBoolean(false)
    private val bottomErrorLogged = AtomicBoolean(false)
    private val floatingErrorLogged = AtomicBoolean(false)
    private val smallAppErrorLogged = AtomicBoolean(false)

    @Synchronized
    internal fun hook(targets: ForumPageAdBlockSymbols): InstallOutcome {
        if (!ConfigManager.snapshot().isForumPageAdBlockEnabled) {
            return InstallOutcome.skipped("config disabled")
        }
        if (XposedCompat.module == null) return InstallOutcome.skipped("module unavailable")
        val before = installedMethods.size()
        var count = 0
        var missing = 0
        val failures = ArrayList<String>()

        // Each path works independently; retain successful handles while retrying absent points.
        fun install(label: String, action: () -> Int) {
            try {
                val installed = action()
                if (installed == 0) {
                    missing++
                    failures += "$label missing"
                }
                count += installed
            } catch (failure: Throwable) {
                failures += "$label: ${failure.javaClass.simpleName}: ${failure.message}"
            }
        }

        install("response") { installResponseSanitizer(targets) }
        install("bottom") { installBottomDataSanitizer(targets) }
        install("game") { installBottomGameBarBlocker(targets) }
        install("rain") { installRainMapperBlocker(targets) }
        install("dialog") { installBusinessPromotDialogBlocker(targets) }
        install("floating") { installFloatingBarBlocker(targets) }
        install("biz") { installBusinessPromotBizBlocker(targets) }
        install("smallAppNav") { installSmallAppNavBlocker(targets) }
        val dispatchers = targets.smallAppCardDispatchMethods
        if (dispatchers.isEmpty()) install("moreSection") { 0 }
        for (method in dispatchers) {
            install("moreSection[${method.declaringClass.name}.${method.name}]") { installMoreSectionBlocker(method) }
        }

        val state = when {
            count == 0 && missing == failures.size -> InstallState.SKIPPED
            count == 0 -> InstallState.FAILED
            failures.isNotEmpty() -> InstallState.PARTIAL
            installedMethods.size() == before -> InstallState.ALREADY_INSTALLED
            else -> InstallState.INSTALLED
        }
        return InstallOutcome(state, count, failures.takeIf { it.isNotEmpty() }?.joinToString("; "))
    }

    private fun installResponseSanitizer(targets: ForumPageAdBlockSymbols): Int {
        val mod = XposedCompat.module ?: return 0
        val method = targets.responseParserMethod ?: return 0
        val fields = targets.responseAdFields
        if (fields.isEmpty()) return 0
        val patches = fields.map { it to defaultValue(it.type) }

        installedMethods.install(method) {
            RuntimeHooks.builder(mod, method, "ForumPageAdBlockHook", "installResponseSanitizer:method").intercept { chain ->
                val result = chain.proceed()
                if (ConfigManager.snapshot().isForumPageAdBlockEnabled) {
                    clearFields(chain.thisObject, patches, responseErrorLogged, "response fields")
                }
                result
            }
        }
        return 1
    }

    private fun installBottomDataSanitizer(targets: ForumPageAdBlockSymbols): Int {
        val mod = XposedCompat.module ?: return 0
        val method = targets.bottomDataMapperMethod ?: return 0
        val setters = targets.bottomDataSetterMethods
        if (setters.isEmpty()) return 0

        installedMethods.install(method) {
            RuntimeHooks.builder(mod, method, "ForumPageAdBlockHook", "installBottomDataSanitizer:method").intercept { chain ->
                val result = chain.proceed()
                if (ConfigManager.snapshot().isForumPageAdBlockEnabled) {
                    invokeNullSetters(result, setters, bottomErrorLogged, "bottom data")
                }
                result
            }
        }
        return 1
    }

    private fun installBottomGameBarBlocker(targets: ForumPageAdBlockSymbols): Int {
        val mod = XposedCompat.module ?: return 0
        val method = targets.bottomGameBarMapperMethod ?: return 0

        installedMethods.install(method) {
            RuntimeHooks.builder(mod, method, "ForumPageAdBlockHook", "installBottomGameBarBlocker:method").intercept { chain ->
                if (ConfigManager.snapshot().isForumPageAdBlockEnabled) {
                    null
                } else {
                    chain.proceed()
                }
            }
        }
        return 1
    }

    private fun installRainMapperBlocker(targets: ForumPageAdBlockSymbols): Int {
        val mod = XposedCompat.module ?: return 0
        val method = targets.rainMapperMethod ?: return 0

        installedMethods.install(method) {
            RuntimeHooks.builder(mod, method, "ForumPageAdBlockHook", "installRainMapperBlocker:method").intercept { chain ->
                if (ConfigManager.snapshot().isForumPageAdBlockEnabled) {
                    null
                } else {
                    chain.proceed()
                }
            }
        }
        return 1
    }

    private fun installBusinessPromotDialogBlocker(targets: ForumPageAdBlockSymbols): Int {
        val mod = XposedCompat.module ?: return 0
        val method = targets.businessPromotShowMethod ?: return 0

        installedMethods.install(method) {
            RuntimeHooks.builder(mod, method, "ForumPageAdBlockHook", "installBusinessPromotDialogBlocker:method").intercept { chain ->
                if (ConfigManager.snapshot().isForumPageAdBlockEnabled) {
                    BlockCountStats.recordAdOnce(chain.args.getOrNull(1))
                    false
                } else {
                    chain.proceed()
                }
            }
        }
        return 1
    }

    private fun installFloatingBarBlocker(targets: ForumPageAdBlockSymbols): Int {
        val mod = XposedCompat.module ?: return 0
        val method = targets.gameFloatingBarShowMethod
        val field = targets.gameFloatingBarField
        if (method == null && field == null) return 0

        if (method != null) {
            installedMethods.install(method) {
                RuntimeHooks.builder(mod, method, "ForumPageAdBlockHook", "installFloatingBarBlocker:method").intercept { chain ->
                    if (!ConfigManager.snapshot().isForumPageAdBlockEnabled) {
                        return@intercept chain.proceed()
                    }
                    hideFloatingBar(chain.thisObject, field)
                    null
                }
            }
            return 1
        }
        return 0
    }

    private fun installBusinessPromotBizBlocker(targets: ForumPageAdBlockSymbols): Int {
        val mod = XposedCompat.module ?: return 0
        val method = targets.businessPromotJumpMethod ?: return 0

        installedMethods.install(method) {
            RuntimeHooks.builder(mod, method, "ForumPageAdBlockHook", "installBusinessPromotBizBlocker:method").intercept { chain ->
                if (ConfigManager.snapshot().isForumPageAdBlockEnabled) {
                    null
                } else {
                    chain.proceed()
                }
            }
        }
        return 1
    }

    private fun installSmallAppNavBlocker(targets: ForumPageAdBlockSymbols): Int {
        val mod = XposedCompat.module ?: return 0
        val isAiAppMethod = targets.smallAppIsAiAppMethod ?: return 0
        val hasGuideMethod = targets.smallAppHasGuideMethod ?: return 0
        val categoryField = targets.smallAppGuideCategoryField ?: return 0

        installedMethods.install(isAiAppMethod) {
            RuntimeHooks.builder(mod, isAiAppMethod, "ForumPageAdBlockHook", "installSmallAppNavBlocker:isAiApp").intercept { chain ->
                if (ConfigManager.snapshot().isForumPageAdBlockEnabled) {
                    false
                } else {
                    chain.proceed()
                }
            }
        }
        installedMethods.install(hasGuideMethod) {
            RuntimeHooks.builder(mod, hasGuideMethod, "ForumPageAdBlockHook", "installSmallAppNavBlocker:hasGuide").intercept { chain ->
                if (ConfigManager.snapshot().isForumPageAdBlockEnabled && isSmallAppGuideOwner(chain.thisObject, categoryField)) {
                    false
                } else {
                    chain.proceed()
                }
            }
        }
        return 2
    }

    private fun installMoreSectionBlocker(method: Method): Int {
        val mod = XposedCompat.module ?: return 0
        installedMethods.install(method) {
            RuntimeHooks.builder(mod, method, "ForumPageAdBlockHook", "installMoreSectionBlocker:method").intercept { chain ->
                if (ConfigManager.snapshot().isForumPageAdBlockEnabled) {
                    removeMoreSection(chain.args.getOrNull(2) as? JSONObject)
                }
                chain.proceed()
            }
        }
        return 1
    }

    internal fun isSmallAppGuideOwner(owner: Any?, categoryField: Field): Boolean {
        if (owner == null) return false
        return try {
            categoryField.get(owner) as? String == SMALL_APP_GUIDE_CATEGORY
        } catch (t: Throwable) {
            logErrorOnce(smallAppErrorLogged, "read small app guide category FAILED", t)
            false
        }
    }

    internal fun removeMoreSection(payload: JSONObject?) {
        if (payload == null) return
        // The section header, small_card offers and area_data cards share this container.
        payload.remove("card_activity")
        payload.optJSONObject("data")?.remove("card_activity")
    }

    private fun clearFields(
        target: Any?,
        patches: List<Pair<Field, Any?>>,
        errorLogged: AtomicBoolean,
        label: String,
    ) {
        if (target == null) return
        try {
            for ((field, value) in patches) {
                field.set(target, value)
            }
        } catch (t: Throwable) {
            logErrorOnce(errorLogged, "clear $label FAILED", t)
        }
    }

    private fun defaultValue(type: Class<*>): Any? {
        return when (type) {
            java.lang.Boolean.TYPE -> false
            java.lang.Byte.TYPE -> 0.toByte()
            java.lang.Character.TYPE -> 0.toChar()
            java.lang.Double.TYPE -> 0.0
            java.lang.Float.TYPE -> 0f
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Short.TYPE -> 0.toShort()
            else -> null
        }
    }

    private fun invokeNullSetters(
        target: Any?,
        setters: List<Method>,
        errorLogged: AtomicBoolean,
        label: String,
    ) {
        if (target == null) return
        try {
            for (setter in setters) {
                setter.invoke(target, null)
            }
        } catch (t: Throwable) {
            logErrorOnce(errorLogged, "clear $label FAILED", t)
        }
    }

    private fun hideFloatingBar(owner: Any?, field: Field?): Boolean {
        if (owner == null || field == null) return false
        try {
            val view = field.get(owner) as? View ?: return false
            view.visibility = View.GONE
            view.alpha = 0f
            return true
        } catch (t: Throwable) {
            logErrorOnce(floatingErrorLogged, "hide floating bar FAILED", t)
            return false
        }
    }

    private fun logErrorOnce(flag: AtomicBoolean, message: String, t: Throwable) {
        if (flag.compareAndSet(false, true)) {
            XposedCompat.log("[ForumPageAdBlockHook] $message: ${t.message}")
            XposedCompat.log(t)
        }
    }

}
