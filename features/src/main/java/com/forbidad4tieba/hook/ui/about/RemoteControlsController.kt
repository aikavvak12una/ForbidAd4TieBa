package com.forbidad4tieba.hook.ui.about

import android.content.Context
import com.forbidad4tieba.hook.config.RemoteEnvironmentState
import com.forbidad4tieba.hook.contracts.BuildIdentity
import com.forbidad4tieba.hook.core.XposedCompat

/** Applies evaluated remote environment controls and enqueues matched custom dialogs. */
internal object RemoteControlsController {
    private val lock = Any()

    fun apply(
        context: Context,
        controls: RemoteControls,
        environment: RuntimeEnvironment,
        accountId: String?,
    ) {
        synchronized(lock) {
            val identity = BuildIdentity.current
            val result = RemoteControlPolicy.evaluate(
                rules = controls.rules,
                conditionContext = RemoteControlPolicy.RemoteConditionContext(
                    environment = environment,
                    accountId = accountId,
                    moduleVersionCode = identity.versionCode,
                    moduleVersionName = identity.versionName,
                ),
            )
            RemoteEnvironmentState.applyRemoteEnvironmentControls(
                context = context,
                showWarningDialog = result.showWarningDialog,
                lockHiddenFeatures = result.lockHiddenFeatures,
            )
            RemoteCustomDialogs.enqueueCustomDialogs(context, result.customDialogs)
            XposedCompat.logD {
                "[AboutInfo] remote controls applied: " +
                    "showWarningDialog=${result.showWarningDialog} lockHiddenFeatures=${result.lockHiddenFeatures} " +
                    "matchedRules=${result.matchedRuleCount} customDialogs=${result.customDialogs.size}"
            }
        }
    }
}
