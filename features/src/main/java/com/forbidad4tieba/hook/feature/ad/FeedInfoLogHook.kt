package com.forbidad4tieba.hook.feature.ad

import com.forbidad4tieba.hook.core.RuntimeHooks
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.symbol.model.FeedInfoLogSymbols
import com.forbidad4tieba.hook.core.XposedCompat

object FeedInfoLogHook {
    private const val TAG = "[FeedInfoLogHook]"

    internal fun hook(symbols: FeedInfoLogSymbols) {
        val mod = XposedCompat.module ?: return
        val formatter = FeedInfoLogFormatter(symbols.schema)
        val sampler = FeedInfoLogSampler()
        RuntimeHooks.builder(mod, symbols.bindMethod, "FeedInfoLogHook", "hook:symbols.bindMethod").intercept { chain ->
            val result = chain.proceed()
            if (!ConfigManager.snapshot().isDetailedLoggingEnabled) return@intercept result
            if (!sampler.shouldSample()) return@intercept result
            try {
                val cardData = chain.args.firstOrNull() ?: return@intercept result
                XposedCompat.logDChunked(TAG, formatter.format(cardData))
            } catch (t: Throwable) {
                XposedCompat.logD("$TAG error: ${t.message}")
            }
            result
        }
        XposedCompat.log(
            "$TAG hook INSTALLED: ${symbols.bindMethod.declaringClass.name}.${symbols.bindMethod.name}",
        )
    }
}
