package com.forbidad4tieba.hook.feature.web

import android.os.SystemClock
import android.webkit.WebView
import com.forbidad4tieba.hook.contracts.MemberAccess
import com.forbidad4tieba.hook.core.StableTiebaHookPoints
import com.forbidad4tieba.hook.utils.ReflectionUtils
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.net.URI
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap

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

internal fun normalizeWebUrl(url: String?): String? =
    if (url.isNullOrBlank()) null else url.trim().lowercase(Locale.ROOT)

internal fun collectWebViewUrlMethods(classLoader: ClassLoader): List<Method> {
    val candidateClasses = linkedSetOf<Class<*>>(WebView::class.java)
    for (className in StableTiebaHookPoints.FOLLOWED_TAB_WEB_VIEW_CLASS_NAMES) {
        MemberAccess.findClassOrNull(className, classLoader)?.let(candidateClasses::add)
    }
    val methods = linkedSetOf<Method>()
    for (clazz in candidateClasses) {
        ReflectionUtils.findMethodInHierarchy(clazz, "loadUrl", String::class.java)?.let(methods::add)
        ReflectionUtils.findMethodInHierarchy(clazz, "loadUrl", String::class.java, Map::class.java)?.let(methods::add)
        ReflectionUtils.findMethodInHierarchy(clazz, "postUrl", String::class.java, ByteArray::class.java)?.let(methods::add)
    }
    return methods.filter { method ->
        !Modifier.isStatic(method.modifiers) &&
            (method.name == "loadUrl" || method.name == "postUrl") &&
            method.parameterTypes.firstOrNull() == String::class.java &&
            (method.name != "postUrl" || (method.parameterTypes.size == 2 && method.parameterTypes[1] == ByteArray::class.java))
    }
}

/** Per-view schedule dedupe window and per-URL injection log dedupe; keys stay weakly referenced. */
internal class WebViewInjectionTracker<K : Any>(private val dedupeWindowMs: Long = 1200L) {
    private data class ScheduleStamp(val url: String, val uptimeMs: Long)

    private val scheduled = Collections.synchronizedMap(WeakHashMap<K, ScheduleStamp>())
    private val logged = Collections.synchronizedMap(WeakHashMap<K, String>())

    fun tryAcquireSchedule(target: K, url: String): Boolean {
        val now = SystemClock.uptimeMillis()
        synchronized(scheduled) {
            val previous = scheduled[target]
            if (previous != null && previous.url == url && now - previous.uptimeMs <= dedupeWindowMs) {
                return false
            }
            scheduled[target] = ScheduleStamp(url, now)
            return true
        }
    }

    fun tryMarkLogged(target: K, url: String): Boolean {
        synchronized(logged) {
            if (logged[target] == url) return false
            logged[target] = url
            return true
        }
    }

    fun clear(target: K) {
        scheduled.remove(target)
        logged.remove(target)
    }
}
