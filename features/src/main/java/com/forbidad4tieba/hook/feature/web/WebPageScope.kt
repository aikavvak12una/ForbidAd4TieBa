package com.forbidad4tieba.hook.feature.web

import java.net.URI

/** Page paths and scope markers must belong to the URL itself, not a nested destination. */
internal fun isWebPageUrl(url: String?, path: String, requiredQuery: String? = null, alternatePath: String? = null): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = try { URI(url.trim()) } catch (_: Exception) { return false }
    if (!uri.scheme.equals("https", true) && !uri.scheme.equals("http", true)) return false
    if (uri.host.isNullOrBlank()) return false
    if (!uri.rawPath.equals(path, true) && (alternatePath == null || !uri.rawPath.equals(alternatePath, true))) return false
    if (requiredQuery == null) return true
    val key = requiredQuery.substringBefore('=')
    return uri.rawQuery?.split('&')?.filter { it.substringBefore('=').equals(key, true) }
        ?.singleOrNull()?.equals(requiredQuery, true) == true
}
