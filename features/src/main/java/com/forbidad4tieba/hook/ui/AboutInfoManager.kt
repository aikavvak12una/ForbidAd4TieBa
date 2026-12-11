package com.forbidad4tieba.hook.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.forbidad4tieba.hook.config.FeatureFailureStore
import com.forbidad4tieba.hook.contracts.BuildIdentity
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.ui.about.AboutDocument
import com.forbidad4tieba.hook.ui.about.AboutInfoRepository
import com.forbidad4tieba.hook.ui.about.AboutItem
import com.forbidad4tieba.hook.ui.about.AboutTelemetry
import com.forbidad4tieba.hook.ui.about.ManifestSyncResult
import com.forbidad4tieba.hook.ui.about.RemoteControlPolicy
import com.forbidad4tieba.hook.ui.about.RemoteControls
import com.forbidad4tieba.hook.ui.about.RemoteControlsController
import com.forbidad4tieba.hook.ui.about.RemoteCustomDialog
import com.forbidad4tieba.hook.ui.about.RemoteCustomDialogs
import com.forbidad4tieba.hook.ui.about.RemotePrompt
import com.forbidad4tieba.hook.ui.about.RemoteUpdatePolicy
import com.forbidad4tieba.hook.ui.about.RuntimeEnvironmentProvider
import com.forbidad4tieba.hook.utils.ReflectionUtils
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Coordinates delayed startup manifest sync, manual update checks, controls and telemetry. */
object AboutInfoManager {
    private const val STARTUP_SYNC_DELAY_MS = 2500L
    private const val ACCOUNT_ID_MAX_ATTEMPTS = 3
    private const val ACCOUNT_ID_RETRY_INTERVAL_MS = 2000L

    @Volatile private var cachedRemoteItems: List<AboutItem>? = null
    private val startupSyncScheduled = AtomicBoolean(false)
    private val manualCheckRunning = AtomicBoolean(false)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    internal fun hasPendingRemotePrompts(): Boolean = RemoteCustomDialogs.hasPending()
    internal fun pollPendingRemotePrompt(): RemotePrompt? = RemoteCustomDialogs.poll()
    internal fun markRemoteCustomDialogAcknowledged(context: Context, dialog: RemoteCustomDialog) =
        RemoteCustomDialogs.acknowledge(context, dialog)

    fun loadCachedItemsForSettings(context: Context? = null): List<AboutItem> {
        cachedRemoteItems?.let { return it }
        if (context == null) return emptyList()
        val app = context.applicationContext ?: context
        val items = AboutInfoRepository.cached(app)?.payload?.items.orEmpty()
        cachedRemoteItems = items
        return items
    }

    fun runtimeEnvironmentJsonForSettings(context: Context): String {
        FeatureFailureStore.init(context)
        val json = RuntimeEnvironmentProvider.get(context).toJson()
        json.put("capturedFailures", FeatureFailureStore.toJsonArray())
        return json.toString(2)
    }

    /**
     * Schedules a single delayed background worker after host startup so manifest checks,
     * environment controls, update prompts and telemetry never contend with cold-start rendering.
     */
    fun fetchAtStartupIfNeeded(context: Context) {
        val app = context.applicationContext ?: context
        if (!startupSyncScheduled.compareAndSet(false, true)) return
        mainHandler.postDelayed({
            thread(name = "tbhook-manifest-sync", isDaemon = true) {
                runStartupSync(app)
            }
        }, STARTUP_SYNC_DELAY_MS)
    }

    /** Manually refreshes the signed manifest from Settings, bypassing ignore and 24h snooze. */
    fun checkForUpdateManually(
        context: Context,
        onAboutItemsUpdated: ((List<AboutItem>) -> Unit)? = null,
    ) {
        val app = context.applicationContext ?: context
        val activityRef = WeakReference(ReflectionUtils.findActivityFromContext(context))
        if (!manualCheckRunning.compareAndSet(false, true)) {
            Toast.makeText(app, UiText.Settings.CHECK_UPDATE_CHECKING, Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(app, UiText.Settings.CHECK_UPDATE_CHECKING, Toast.LENGTH_SHORT).show()
        thread(name = "tbhook-manual-update-check", isDaemon = true) {
            try {
                val syncResult = AboutInfoRepository.sync(app)
                val document = when (syncResult) {
                    is ManifestSyncResult.Updated -> syncResult.document
                    is ManifestSyncResult.NotModified -> syncResult.document
                    is ManifestSyncResult.Failed -> null
                }
                if (document == null) {
                    mainHandler.post {
                        Toast.makeText(app, UiText.Settings.CHECK_UPDATE_FAILED, Toast.LENGTH_SHORT).show()
                    }
                    return@thread
                }

                val payload = document.payload
                cachedRemoteItems = payload.items
                val environment = RuntimeEnvironmentProvider.get(app)
                val accountId = TiebaAccountIdentity.currentAccountId(app)
                RemoteControlsController.apply(app, payload.controls, environment, accountId)

                val current = BuildIdentity.current
                val notice = RemoteUpdatePolicy.resolveNotice(
                    update = payload.update,
                    currentVersionCode = current.versionCode,
                    currentVersionName = current.versionName,
                )
                mainHandler.post {
                    onAboutItemsUpdated?.invoke(payload.items)
                    if (notice != null) {
                        val hostActivity = activityRef.get()
                            ?.takeUnless { it.isFinishing || it.isDestroyed }
                            ?: ModuleForegroundActivityTracker.currentActivity()
                        if (hostActivity != null) {
                            RemoteCustomDialogInstaller.showUpdateDialogNow(hostActivity, notice)
                        } else {
                            RemoteCustomDialogs.enqueueAutoUpdateNotice(app, notice)
                        }
                    } else {
                        Toast.makeText(
                            app,
                            UiText.Settings.checkUpdateUpToDate(current.versionName, current.versionCode),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            } catch (failure: Throwable) {
                XposedCompat.logW("[AboutInfo] manual update check crashed: ${failure.message}")
                XposedCompat.log(failure)
                mainHandler.post {
                    Toast.makeText(app, UiText.Settings.CHECK_UPDATE_FAILED, Toast.LENGTH_SHORT).show()
                }
            } finally {
                manualCheckRunning.set(false)
            }
        }
    }

    private fun runStartupSync(app: Context) {
        try {
            val syncResult = AboutInfoRepository.sync(app)
            val activeDocument: AboutDocument? = when (syncResult) {
                is ManifestSyncResult.Updated -> {
                    XposedCompat.logD {
                        "[AboutInfo] manifest updated: url=${syncResult.document.url} " +
                            "revision=${syncResult.document.payload.revision} " +
                            "bytes=${syncResult.document.bytes} elapsedMs=${syncResult.document.elapsedMs}"
                    }
                    syncResult.document
                }
                is ManifestSyncResult.NotModified -> syncResult.document
                is ManifestSyncResult.Failed -> {
                    XposedCompat.logW("[AboutInfo] manifest sync failed across all sources; using verified cache=${syncResult.cached != null}")
                    syncResult.cached
                }
            }

            val environment = RuntimeEnvironmentProvider.get(app)
            if (activeDocument == null) {
                RemoteControlsController.apply(app, RemoteControls.DEFAULT, environment, accountId = null)
                return
            }

            val payload = activeDocument.payload
            cachedRemoteItems = payload.items

            val needsAccountId = RemoteControlPolicy.dependsOnAccountId(payload.controls) ||
                payload.telemetry.isNotEmpty()
            val accountId = if (needsAccountId) resolveAccountIdBounded(app) else null

            RemoteControlsController.apply(app, payload.controls, environment, accountId)

            val current = BuildIdentity.current
            RemoteUpdatePolicy.resolveNotice(
                update = payload.update,
                currentVersionCode = current.versionCode,
                currentVersionName = current.versionName,
            )?.let { notice ->
                RemoteCustomDialogs.enqueueAutoUpdateNotice(app, notice)
            }

            AboutTelemetry.reportSync(app, payload.telemetry, environment, accountId)
        } catch (failure: Throwable) {
            XposedCompat.logW("[AboutInfo] startup sync crashed: ${failure.message}")
            XposedCompat.log(failure)
        }
    }

    private fun resolveAccountIdBounded(app: Context): String? {
        for (attempt in 0 until ACCOUNT_ID_MAX_ATTEMPTS) {
            TiebaAccountIdentity.currentAccountId(app)?.let { return it }
            if (attempt + 1 < ACCOUNT_ID_MAX_ATTEMPTS) {
                Thread.sleep(ACCOUNT_ID_RETRY_INTERVAL_MS)
            }
        }
        return null
    }
}
