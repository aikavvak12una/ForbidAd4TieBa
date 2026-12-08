package com.forbidad4tieba.hook.ui.about

import android.content.Context
import com.forbidad4tieba.hook.config.ConfigManager

/** Evaluates update availability, multi-version changelog aggregation, ignore and 24h snooze. */
internal object RemoteUpdatePolicy {
    internal const val SNOOZE_DURATION_MS = 24L * 60L * 60L * 1000L
    private const val KEY_IGNORED_VERSION_CODE = "remote_update_ignored_version_code"
    private const val KEY_SNOOZED_VERSION_CODE = "remote_update_snoozed_version_code"
    private const val KEY_SNOOZED_UNTIL_MS = "remote_update_snoozed_until_ms"

    fun resolveNotice(
        update: RemoteUpdateInfo?,
        currentVersionCode: Int,
        currentVersionName: String,
    ): ResolvedUpdateNotice? {
        if (update == null || update.latestVersionCode <= currentVersionCode) return null

        val seenCodes = HashSet<Int>()
        val matchedReleases = ArrayList<RemoteReleaseNote>()
        for (release in update.releases) {
            if (release.versionCode <= currentVersionCode || release.versionCode > update.latestVersionCode) {
                continue
            }
            if (seenCodes.add(release.versionCode)) {
                matchedReleases.add(release)
            }
        }
        matchedReleases.sortByDescending { it.versionCode }

        val oldestMatchedCode = matchedReleases.lastOrNull()?.versionCode
        val hasOlderOmittedVersions = oldestMatchedCode == null || oldestMatchedCode > currentVersionCode + 1

        return ResolvedUpdateNotice(
            currentVersionCode = currentVersionCode,
            currentVersionName = currentVersionName,
            latestVersionCode = update.latestVersionCode,
            latestVersionName = update.latestVersionName,
            downloadUrl = update.downloadUrl,
            skippedVersionCount = update.latestVersionCode - currentVersionCode,
            releases = matchedReleases,
            hasOlderOmittedVersions = hasOlderOmittedVersions,
        )
    }

    fun shouldAutoPrompt(
        context: Context,
        notice: ResolvedUpdateNotice,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val prefs = ConfigManager.getModuleStatePrefs(context)
        return shouldAutoPromptForState(
            latestVersionCode = notice.latestVersionCode,
            ignoredVersionCode = prefs.getInt(KEY_IGNORED_VERSION_CODE, 0),
            snoozedVersionCode = prefs.getInt(KEY_SNOOZED_VERSION_CODE, 0),
            snoozedUntilMs = prefs.getLong(KEY_SNOOZED_UNTIL_MS, 0L),
            nowMs = nowMs,
        )
    }

    internal fun shouldAutoPromptForState(
        latestVersionCode: Int,
        ignoredVersionCode: Int,
        snoozedVersionCode: Int,
        snoozedUntilMs: Long,
        nowMs: Long,
    ): Boolean {
        if (latestVersionCode <= ignoredVersionCode) return false
        if (latestVersionCode <= snoozedVersionCode && nowMs < snoozedUntilMs) return false
        return true
    }

    fun markIgnored(context: Context, versionCode: Int) {
        val prefs = ConfigManager.getModuleStatePrefs(context)
        val currentIgnored = prefs.getInt(KEY_IGNORED_VERSION_CODE, 0)
        prefs.edit()
            .putInt(KEY_IGNORED_VERSION_CODE, maxOf(currentIgnored, versionCode))
            .apply()
    }

    fun markSnoozed24h(
        context: Context,
        versionCode: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        ConfigManager.getModuleStatePrefs(context).edit()
            .putInt(KEY_SNOOZED_VERSION_CODE, versionCode)
            .putLong(KEY_SNOOZED_UNTIL_MS, nowMs + SNOOZE_DURATION_MS)
            .apply()
    }
}
