package com.forbidad4tieba.hook

import com.forbidad4tieba.hook.config.FeatureFailureStore
import com.forbidad4tieba.hook.core.RuntimeHooks

/**
 * Connects runtime hook installation and callback failures to [FeatureFailureStore].
 */
internal object FeatureFailureReporter {
    fun install() {
        HookInstaller.onInstallFailure = { record, failureKey ->
            val reason = record.outcome.reason?.takeIf { it.isNotBlank() } ?: record.outcome.state.name
            val message = "${record.outcome.state.name}: $reason"
            FeatureFailureStore.recordRuntimeFailure(
                source = "install",
                owner = record.id,
                prefKey = failureKey,
                message = message,
                showToast = true,
            )
        }
        RuntimeHooks.onCallbackFailure = { owner, purpose, failure, failureKey ->
            val detail = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}".trimEnd(':', ' ')
            val message = if (purpose.isNotBlank() && purpose != "entry") "$purpose: $detail" else detail
            FeatureFailureStore.recordRuntimeFailure(
                source = "runtime",
                owner = owner,
                prefKey = failureKey,
                message = message,
                showToast = true,
            )
        }
    }
}
