package com.forbidad4tieba.hook.symbol.model

import java.net.URI
import java.net.URISyntaxException
import java.lang.reflect.Modifier

data class NativeOfflineTrialExportPostInput(
    val postId: Long,
    val floor: Int,
    val createdAt: Int,
    val authorId: Long?,
    val proto: ByteArray,
)

data class NativeOfflineTrialExportAuthor(
    val userId: Long,
    val nickname: String,
    val portraits: List<String>,
    val details: NativeOfflineTrialAuthorDetails = NativeOfflineTrialAuthorDetails(),
)

data class NativeOfflineTrialAuthorDetails(
    val location: String? = null,
    val forumLevel: Int? = null,
    val forumLevelName: String? = null,
    val staffRole: String? = null,
    val staffDescription: String? = null,
    val badges: List<NativeOfflineTrialAuthorBadge> = emptyList(),
)

data class NativeOfflineTrialAuthorBadge(val type: String, val description: String, val label: String?)

sealed interface NativeOfflineTrialLink {
    data class User(val id: Long) : NativeOfflineTrialLink {
        init { require(id > 0L) }
    }

    class Portrait private constructor(val value: String) : NativeOfflineTrialLink {
        override fun equals(other: Any?) = other is Portrait && value == other.value
        override fun hashCode() = value.hashCode()

        companion object {
            private val token = Regex("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*")

            fun parse(raw: String?): Portrait? = raw?.substringBefore('?')?.takeIf {
                it.length in 1..160 && token.matches(it)
            }?.let(::Portrait)
        }
    }

    class Web private constructor(val uri: URI) : NativeOfflineTrialLink {
        override fun equals(other: Any?) = other is Web && uri == other.uri
        override fun hashCode() = uri.hashCode()

        companion object {
            fun parse(raw: String?): Web? {
                if (raw.isNullOrEmpty() || raw.length > 4096) return null
                val address = try { URI(raw) } catch (_: URISyntaxException) { return null }
                val normalized = address.toASCIIString()
                return if ((address.scheme.equals("http", true) || address.scheme.equals("https", true)) &&
                    address.host != null && address.rawUserInfo == null && address.port in -1..65535 &&
                    normalized.length <= 4096
                ) Web(URI(normalized)) else null
            }
        }
    }
}

data class NativeOfflineTrialExportPost(
    val postId: Long,
    val floor: Int,
    val createdAt: Int,
    val authorId: Long?,
    val author: NativeOfflineTrialExportAuthor?,
    val content: List<NativeOfflineTrialExportBlock>,
    val subposts: List<NativeOfflineTrialExportPost> = emptyList(),
    val agreeCount: Long? = null,
    val subpostCount: Int? = null,
)

internal class NativeOfflineAgreeCount(owner: Class<*>) {
    private val agree = runCatching {
        owner.getDeclaredField("agree").apply {
            require(!Modifier.isStatic(modifiers) && type.name == "tbclient.Agree")
            isAccessible = true
        }
    }.getOrNull()
    private val count = runCatching {
        agree?.type?.getDeclaredField("agree_num")?.apply {
            require(!Modifier.isStatic(modifiers) && type == java.lang.Long::class.java)
            isAccessible = true
        }
    }.getOrNull()

    fun read(value: Any): Long? = agree?.get(value)?.let { (count?.get(it) as? Long)?.takeIf { it >= 0L } }
}

sealed interface NativeOfflineTrialExportBlock {
    data class Text(val value: String, val link: NativeOfflineTrialLink? = null) : NativeOfflineTrialExportBlock
    data class Image(val key: String, val alt: String, val width: Int? = null, val height: Int? = null, val meme: Boolean = false) : NativeOfflineTrialExportBlock
    data object Missing : NativeOfflineTrialExportBlock
}

internal fun projectNativeOfflineExportContent(
    type: Int?,
    text: String?,
    imageKey: String?,
    mention: NativeOfflineTrialLink? = null,
    link: NativeOfflineTrialLink.Web? = null,
): List<NativeOfflineTrialExportBlock> {
    val blocks = ArrayList<NativeOfflineTrialExportBlock>(2)
    val value = text?.takeIf(String::isNotBlank)
    when (type) {
        NativeOfflinePbContentImages.TEXT_CONTENT_TYPE -> value?.let { blocks += NativeOfflineTrialExportBlock.Text(it, link) }
        NativeOfflinePbContentImages.MENTION_CONTENT_TYPE -> value?.let { blocks += NativeOfflineTrialExportBlock.Text(it, mention) }
        in NativeOfflinePbContentImages.IMAGE_CONTENT_TYPES -> {
            if (imageKey != null) {
                blocks += NativeOfflineTrialExportBlock.Image(imageKey, value.orEmpty())
            } else {
                blocks += NativeOfflineTrialExportBlock.Missing
            }
        }
        else -> {
            val label = value ?: link?.uri?.toASCIIString()
            label?.let { blocks += NativeOfflineTrialExportBlock.Text(it, link) }
            if (link == null) blocks += NativeOfflineTrialExportBlock.Missing
        }
    }
    return blocks
}
