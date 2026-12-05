package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import java.util.Base64

internal object NativeOfflineReaderLink {
    private const val PREFIX = "/out/"
    private val userId = Regex("[1-9][0-9]{0,18}")
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()

    fun path(link: NativeOfflineTrialLink): String = PREFIX + when (link) {
        is NativeOfflineTrialLink.User -> "user/${link.id}"
        is NativeOfflineTrialLink.Portrait -> "portrait/${link.value}"
        is NativeOfflineTrialLink.Web -> "web/${encoder.encodeToString(link.uri.toASCIIString().toByteArray(Charsets.US_ASCII))}"
    }

    fun parse(path: String): NativeOfflineTrialLink? {
        if (!path.startsWith(PREFIX)) return null
        val route = path.removePrefix(PREFIX)
        val value = route.substringAfter('/', "")
        return when (route.substringBefore('/')) {
            "user" -> value.takeIf(userId::matches)?.toLongOrNull()?.let { NativeOfflineTrialLink.User(it) }
            "portrait" -> NativeOfflineTrialLink.Portrait.parse(value)?.takeIf { it.value == value }
            "web" -> {
                if (value.length !in 1..5462) return null
                val url = try { decoder.decode(value).toString(Charsets.US_ASCII) } catch (_: IllegalArgumentException) { return null }
                NativeOfflineTrialLink.Web.parse(url)?.takeIf { path(it) == path }
            }
            else -> null
        }
    }
}
