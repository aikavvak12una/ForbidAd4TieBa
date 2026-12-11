package com.forbidad4tieba.hook

import com.forbidad4tieba.hook.config.FeatureFailureStore
import com.forbidad4tieba.hook.config.SettingsCatalog
import com.forbidad4tieba.hook.core.RuntimeHooks

/**
 * Connects runtime hook installation and callback failures to [FeatureFailureStore].
 */
internal object FeatureFailureReporter {
    fun install() {
        HookInstaller.onInstallFailure = { record ->
            val reason = record.outcome.reason?.takeIf { it.isNotBlank() } ?: record.outcome.state.name
            val message = "${record.outcome.state.name}: $reason"
            FeatureFailureStore.recordRuntimeFailure(
                source = "install",
                owner = record.id,
                prefKeys = resolvePrefKeys(record.id),
                message = message,
                showToast = true,
            )
        }
        RuntimeHooks.onCallbackFailure = { owner, purpose, failure ->
            val detail = "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}".trimEnd(':', ' ')
            val message = if (purpose.isNotBlank() && purpose != "entry") "$purpose: $detail" else detail
            FeatureFailureStore.recordRuntimeFailure(
                source = "runtime",
                owner = owner,
                prefKeys = resolvePrefKeys(owner),
                message = message,
                showToast = true,
            )
        }
    }

    internal fun resolvePrefKeys(owner: String): List<String> {
        val keys = linkedSetOf<String>()
        FeatureCatalog.definitions.firstOrNull { it.id == owner }?.toggle?.let { toggle ->
            keys.add(toggle.prefKey)
        }
        if (SettingsCatalog.capabilityFor(owner) != null) {
            keys.add(owner)
        }
        return keys.toList()
    }
}
