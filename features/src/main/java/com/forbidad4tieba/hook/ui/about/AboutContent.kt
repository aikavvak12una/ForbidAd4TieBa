package com.forbidad4tieba.hook.ui.about

import java.net.URI
import java.util.Locale

data class AboutItem(
    val title: String,
    val description: String,
    val url: String?,
)

data class RemoteReleaseNote(
    val versionCode: Int,
    val versionName: String,
    val date: String?,
    val notes: List<String>,
)

data class RemoteUpdateInfo(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val downloadUrl: String,
    val releases: List<RemoteReleaseNote>,
)

data class ResolvedUpdateNotice(
    val currentVersionCode: Int,
    val currentVersionName: String,
    val latestVersionCode: Int,
    val latestVersionName: String,
    val downloadUrl: String,
    val skippedVersionCount: Int,
    val releases: List<RemoteReleaseNote>,
    val hasOlderOmittedVersions: Boolean,
)

data class RemoteCustomDialog(
    val id: String,
    val revision: Int,
    val title: String,
    val message: String,
    val urlButton: RemoteCustomDialogUrlButton?,
) {
    val ackKey: String
        get() = "$id:$revision"
}

data class RemoteCustomDialogUrlButton(
    val text: String,
    val url: String,
)

internal fun isHttpOrHttpsUrl(url: String): Boolean {
    return try {
        val uri = URI(url)
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    } catch (_: Throwable) {
        false
    }
}
