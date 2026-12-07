package com.forbidad4tieba.hook.feature.diagnostic

import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.ReplyServerResponseLogSymbols
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

object ReplyServerResponseLogHook {
    private const val TAG = "[ReplyServerResponseLogHook]"
    private val hooked = AtomicBoolean(false)

    internal fun hook(targets: ReplyServerResponseLogSymbols) {
        val mod = XposedCompat.module ?: return
        if (!hooked.compareAndSet(false, true)) return
        try {
            RuntimeHooks.builder(mod, targets.decodeMethod, "ReplyServerResponseLogHook", "hook:targets.decodeMethod").intercept { chain ->
                val result = chain.proceed()
                if (ConfigManager.snapshot().isDetailedLoggingEnabled) {
                    try {
                        val json = targets.resultJsonField.get(chain.thisObject) as? JSONObject
                        if (json == null) {
                            XposedCompat.logD("$TAG decoded reply response: resultJSON=null")
                        } else {
                            XposedCompat.logDChunked(TAG, "summary=${buildSummary(json)} response=$json")
                        }
                    } catch (t: Throwable) {
                        XposedCompat.logD("$TAG log failed: ${t.message}")
                    }
                }
                result
            }
            XposedCompat.log(
                "$TAG hook INSTALLED: ${targets.decodeMethod.declaringClass.name}.${targets.decodeMethod.name}(int,byte[])",
            )
        } catch (t: Throwable) {
            hooked.set(false)
            XposedCompat.log("$TAG install FAILED: ${t.message}")
            XposedCompat.log(t)
        }
    }

    private fun buildSummary(json: JSONObject): JSONObject {
        val summary = JSONObject()
        copyJsonKeys(summary, json, "tid", "pid", "msg", "pre_msg", "_ext_msg")

        json.optJSONObject("anti_stat")?.let { antiStat ->
            summary.put(
                "anti_stat",
                JSONObject().also {
                    copyJsonKeys(
                        it, antiStat,
                        "reply_private_flag", "hide_stat", "block_stat",
                        "ifpost", "ifposta", "forbid_flag", "forbid_info",
                    )
                },
            )
        }

        json.optJSONObject("error")?.let { error ->
            summary.put(
                "error",
                JSONObject().also { copyJsonKeys(it, error, "errno", "errmsg", "error_user_msg") },
            )
        }

        return summary
    }
}
