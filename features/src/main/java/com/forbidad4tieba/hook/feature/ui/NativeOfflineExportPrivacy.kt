package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportBlock
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialExportPost
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink

/** Export copies drop URL query/fragment credentials and tracking parameters; local content is unchanged. */
internal object NativeOfflineExportPrivacy {
    fun environment(value: NativeOfflineArchiveSaveInfo) = value.toJson().apply { remove("savedAt") }

    fun content(value: NativeOfflinePortableArchive.Content): NativeOfflinePortableArchive.Content = value.copy(
        posts = value.posts.map(::post), subposts = value.subposts.mapValues { (_, rows) -> rows.map(::post) },
    )

    fun post(value: NativeOfflineTrialExportPost): NativeOfflineTrialExportPost = value.copy(
        content = value.content.map { block ->
            val link = (block as? NativeOfflineTrialExportBlock.Text)?.link as? NativeOfflineTrialLink.Web
            if (block !is NativeOfflineTrialExportBlock.Text || link == null) block else {
                val before = link.uri.toASCIIString()
                val uri = link.uri
                val after = "${uri.scheme}://${uri.host}${if (uri.port >= 0) ":${uri.port}" else ""}${uri.rawPath.orEmpty()}"
                val label = if (NativeOfflineTrialLink.Web.parse(block.value)?.uri == uri) after else block.value.replace(before, after)
                block.copy(value = label, link = NativeOfflineTrialLink.Web.parse(after))
            }
        }, subposts = value.subposts.map(::post),
    )
}
