package com.forbidad4tieba.hook.feature.diagnostic

import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.symbol.model.AgreeServerResponseLogSymbols
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

object AgreeServerResponseLogHook {
    private const val TAG = "[AgreeServerResponseLogHook]"
    private val hooked = AtomicBoolean(false)

    internal fun hook(targets: AgreeServerResponseLogSymbols) {
        val mod = XposedCompat.module ?: return
        if (!hooked.compareAndSet(false, true)) return
        try {
            RuntimeHooks.builder(mod, targets.decodeLogicMethod, "AgreeServerResponseLogHook", "hook:targets.decodeLogicMethod").intercept { chain ->
                val result = chain.proceed()
                if (ConfigManager.snapshot().isDetailedLoggingEnabled) {
                    try {
                        val json = chain.args.getOrNull(1) as? JSONObject
                        if (json == null) {
                            XposedCompat.logD("$TAG decoded agree response: retJson=null")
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
                "$TAG hook INSTALLED: " +
                    "${targets.decodeLogicMethod.declaringClass.name}.${targets.decodeLogicMethod.name}(int,JSONObject)",
            )
        } catch (t: Throwable) {
            hooked.set(false)
            XposedCompat.log("$TAG install FAILED: ${t.message}")
            XposedCompat.log(t)
        }
    }

    private fun buildSummary(json: JSONObject): JSONObject {
        val summary = JSONObject()
        copyJsonKeys(summary, json, "errno", "errmsg", "error_code", "error_msg", "logid", "server_time", "time")

        json.optJSONObject("error")?.let { error ->
            summary.put(
                "error",
                JSONObject().also { copyJsonKeys(it, error, "errno", "errmsg", "error_code", "error_msg", "error_user_msg") },
            )
        }

        json.optJSONObject("data")?.let { data ->
            val dataSummary = JSONObject()
            copyJsonKeys(dataSummary, data, "toast", "toast_msg", "toastMsg", "is_first_agree")
            data.optJSONObject("agree")?.let { agree ->
                dataSummary.put(
                    "agree",
                    JSONObject().also {
                        copyJsonKeys(
                            it, agree,
                            "agree_num", "disagree_num", "diff_agree_num",
                            "agree_type", "has_agree", "score", "is_first_agree",
                        )
                    },
                )
            }
            copyJsonKeys(dataSummary, data, "contri_info")
            summary.put("data", dataSummary)
        }

        return summary
    }
}

internal fun copyJsonKeys(target: JSONObject, source: JSONObject, vararg keys: String) {
    for (key in keys) {
        if (!source.has(key)) continue
        target.put(key, if (source.isNull(key)) JSONObject.NULL else source.opt(key))
    }
}
