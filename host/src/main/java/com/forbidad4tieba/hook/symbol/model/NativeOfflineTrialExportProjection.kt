package com.forbidad4tieba.hook.symbol.model

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URISyntaxException
import java.lang.reflect.Modifier
import java.util.Locale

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
            private const val MAX_CHECKURL_UNWRAP_DEPTH = 3

            fun parse(raw: String?): Web? {
                var current = parseSingle(raw) ?: return null
                for (depth in 0 until MAX_CHECKURL_UNWRAP_DEPTH) {
                    if (!isTiebaCheckUrl(current)) return Web(current)
                    val target = extractCheckUrlTarget(current) ?: return Web(current)
                    val unwrapped = parseSingle(target) ?: return Web(current)
                    current = unwrapped
                }
                return Web(current)
            }

            private fun parseSingle(raw: String?): URI? {
                if (raw.isNullOrEmpty() || raw.length > 4096) return null
                val address = try { URI(raw) } catch (_: URISyntaxException) { return null }
                val normalized = address.toASCIIString()
                return if ((address.scheme.equals("http", true) || address.scheme.equals("https", true)) &&
                    address.host != null && address.rawUserInfo == null && address.port in -1..65535 &&
                    normalized.length <= 4096
                ) URI(normalized) else null
            }

            private fun isTiebaCheckUrl(uri: URI): Boolean {
                val host = uri.host?.lowercase(Locale.ROOT) ?: return false
                if (host != "tieba.baidu.com" && !host.endsWith(".tieba.baidu.com")) return false
                val path = uri.path?.trimEnd('/') ?: return false
                return path.equals("/mo/q/checkurl", ignoreCase = true)
            }

            private fun extractCheckUrlTarget(uri: URI): String? {
                val rawQuery = uri.rawQuery ?: return null
                for (param in rawQuery.split('&')) {
                    val eq = param.indexOf('=')
                    if (eq <= 0) continue
                    val name = formDecode(param.substring(0, eq))
                    if (name.equals("url", ignoreCase = true)) {
                        return formDecode(param.substring(eq + 1)).trim().takeIf(String::isNotEmpty)
                    }
                }
                return null
            }

            private fun formDecode(raw: String): String {
                if ('%' !in raw && '+' !in raw) return raw
                val out = ByteArrayOutputStream(raw.length)
                var index = 0
                var plainStart = 0
                while (index < raw.length) {
                    if (raw[index] == '+') {
                        if (plainStart < index) {
                            out.write(raw.substring(plainStart, index).toByteArray(Charsets.UTF_8))
                        }
                        out.write(32)
                        index++
                        plainStart = index
                        continue
                    }
                    if (raw[index] == '%' && index + 2 < raw.length) {
                        val hi = hexDigit(raw[index + 1])
                        val lo = hexDigit(raw[index + 2])
                        if (hi >= 0 && lo >= 0) {
                            if (plainStart < index) {
                                out.write(raw.substring(plainStart, index).toByteArray(Charsets.UTF_8))
                            }
                            out.write((hi shl 4) or lo)
                            index += 3
                            plainStart = index
                            continue
                        }
                    }
                    index++
                }
                if (plainStart < raw.length) {
                    out.write(raw.substring(plainStart).toByteArray(Charsets.UTF_8))
                }
                return out.toString(Charsets.UTF_8.name())
            }

            private fun hexDigit(char: Char): Int = when (char) {
                in '0'..'9' -> char - '0'
                in 'a'..'f' -> char - 'a' + 10
                in 'A'..'F' -> char - 'A' + 10
                else -> -1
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
