package com.forbidad4tieba.hook.feature.shared

import android.graphics.BitmapFactory
import com.forbidad4tieba.hook.core.XposedCompat
import com.forbidad4tieba.hook.utils.toLowerHex
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Method
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask

internal object ImageOriginalUrlPolicy {
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val MAX_DOWNLOAD_BYTES = 100L * 1024L * 1024L
    private const val COPY_BUFFER_BYTES = 16 * 1024
    private const val MAX_TRACKED_REJECTED_URLS = 256

    private val FORUM_SIGN_TRANSFORM_REGEX = Regex(
        pattern = "^(https?://[^/]+/forum/)([^/]+)/sign=[^/]+/(.*)$",
        option = RegexOption.IGNORE_CASE,
    )
    private val WQ_SEGMENT_DIRECTIVE_REGEX = Regex(
        pattern = "(?:^|[;,&])(?:w|wh|whfpf|q|wq)=",
        option = RegexOption.IGNORE_CASE,
    )
    private val ORIGINAL_CACHE_KEY_REGEX = Regex("^[a-fA-F0-9]{32}$")
    private val WQ_QUERY_KEYS = setOf("w", "q", "wq")
    private const val SIGNED_AUTH_QUERY_KEY = "tbpicau"
    private val KNOWN_PLACEHOLDER_SHA256_BY_SIZE = mapOf(
        4262L to "78218b516cc5d41a1db52298020263c0df2978511bbaa5dda7004a226231c3d5",
        3802L to "09e8d9ad19155d16008b14de50f9b6322f5e51fc94d1063dee3c4b1d4865067d",
    )

    private val pendingDownloads = ConcurrentHashMap<String, FutureTask<Boolean>>()
    private val rejectedHighQualityUrls = ConcurrentHashMap.newKeySet<String>()

    private enum class DownloadStatus {
        OK,
        DEFINITIVE_HTTP_REJECT,
        TRANSIENT_FAILURE,
    }

    fun isHttpUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
    }

    fun hasWqTransform(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (!isHttpUrl(trimmed)) return false
        val withoutFragment = trimmed.substringBefore('#')
        val baseUrl = withoutFragment.substringBefore('?')
        val query = withoutFragment.substringAfter('?', "")
        if (hasWqPathTransform(baseUrl)) return true
        return hasWqQueryParam(query)
    }

    fun hasSignedAuthQuery(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        if (!isHttpUrl(trimmed)) return false
        val withoutFragment = trimmed.substringBefore('#')
        val query = withoutFragment.substringAfter('?', "")
        if (query.isEmpty()) return false
        return query.split('&').any { pair ->
            if (pair.isEmpty()) return@any false
            val key = pair.substringBefore('=').lowercase(Locale.ROOT)
            key == SIGNED_AUTH_QUERY_KEY
        }
    }

    fun stripWqTransform(url: String): String {
        val trimmed = url.trim()
        if (!isHttpUrl(trimmed)) return trimmed
        if (hasSignedAuthQuery(trimmed)) return trimmed

        val fragmentIndex = trimmed.indexOf('#')
        val withoutFragment = if (fragmentIndex >= 0) trimmed.substring(0, fragmentIndex) else trimmed
        val fragment = if (fragmentIndex >= 0) trimmed.substring(fragmentIndex) else ""

        val queryIndex = withoutFragment.indexOf('?')
        val baseUrl = if (queryIndex >= 0) withoutFragment.substring(0, queryIndex) else withoutFragment
        val query = if (queryIndex >= 0) withoutFragment.substring(queryIndex + 1) else null

        val cleanedBase = stripWqPathTransform(baseUrl)
        val cleanedQuery = query?.let(::stripWqQueryParams)

        return buildString(trimmed.length) {
            append(cleanedBase)
            if (!cleanedQuery.isNullOrEmpty()) {
                append('?')
                append(cleanedQuery)
            }
            append(fragment)
        }
    }

    private fun transformedOriginal(url: String): String? {
        if (!hasWqTransform(url)) return null
        // stripWqTransform preserves signed URLs verbatim.
        val stripped = stripWqTransform(url)
        return stripped.takeIf { it != url && isHttpUrl(it) && !isRejectedHighQualityUrl(it) }
    }

    fun selectPreferredOriginalUrl(originalUrl: String?, imageUrl: String?): String? {
        val original = originalUrl?.trim().orEmpty()
        if (isHttpUrl(original)) return transformedOriginal(original) ?: original
        return transformedOriginal(imageUrl?.trim().orEmpty()) ?: original.takeIf { it.isNotEmpty() }
    }

    fun buildHighQualityCandidates(originalUrl: String?, imageUrl: String?): List<String> {
        val candidates = LinkedHashSet<String>()
        val original = originalUrl?.trim().orEmpty()
        val image = imageUrl?.trim().orEmpty()
        if (isHttpUrl(original)) {
            transformedOriginal(original)?.let(candidates::add)
            candidates.add(original)
        }
        if (image != original) transformedOriginal(image)?.let(candidates::add)
        return candidates.toList()
    }

    fun originalCacheName(url: String, tbMd5Method: Method? = null): String? {
        if (tbMd5Method != null) {
            val fromHost = runCatching { tbMd5Method.invoke(null, url) as? String }.getOrNull()
            if (!fromHost.isNullOrBlank()) return fromHost
        }
        return runCatching {
            MessageDigest.getInstance("MD5").digest(url.toByteArray(Charsets.UTF_8)).toLowerHex()
        }.getOrNull()
    }

    fun resolveHostOriginalCacheFile(
        cacheDir: File,
        url: String,
        tbMd5Method: Method,
        storageFileGetInstanceMethod: Method,
        storageFileGetDirectoryNameMethod: Method,
    ): File? {
        val md5 = runCatching { tbMd5Method.invoke(null, url) as? String }
            .getOrNull()
            ?.takeIf { ORIGINAL_CACHE_KEY_REGEX.matches(it) }
            ?: return null
        val storageInstance = runCatching { storageFileGetInstanceMethod.invoke(null) }
            .getOrNull()
            ?: return null
        val directory = runCatching { storageFileGetDirectoryNameMethod.invoke(storageInstance, md5) as? String }
            .getOrNull()
            ?.takeIf { it.isNotBlank() && !it.contains("..") }
            ?: return null
        return File(cacheDir.path + directory, md5)
    }

    fun isRejectedHighQualityUrl(url: String?): Boolean {
        val normalized = url?.trim().orEmpty()
        return normalized.isNotEmpty() && rejectedHighQualityUrls.contains(normalized)
    }

    fun markRejectedHighQualityUrl(url: String?) {
        val normalized = url?.trim().orEmpty()
        if (normalized.isEmpty()) return
        if (rejectedHighQualityUrls.size >= MAX_TRACKED_REJECTED_URLS) {
            rejectedHighQualityUrls.clear()
        }
        rejectedHighQualityUrls.add(normalized)
    }

    internal fun clearRuntimeCachesForTest() {
        rejectedHighQualityUrls.clear()
    }

    fun isKnownPlaceholderImage(file: File): Boolean {
        if (!file.isFile) return false
        val expectedSha256 = KNOWN_PLACEHOLDER_SHA256_BY_SIZE[file.length()] ?: return false
        val actualSha256 = runCatching {
            MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toLowerHex()
        }.getOrNull() ?: return false
        return actualSha256 == expectedSha256
    }

    fun isValidImageFile(file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        if (isKnownPlaceholderImage(file)) return false
        return runCatching {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            options.outWidth > 0 && options.outHeight > 0
        }.getOrDefault(false)
    }

    /** Save and share workers use the same original-cache path, including for signed URLs. */
    fun ensureOriginal(url: String, file: File): Boolean {
        val key = file.absolutePath
        val task = FutureTask {
            isValidImageFile(file) || downloadVerifiedImageToFile(url, file)
        }
        val running = pendingDownloads.putIfAbsent(key, task)
        return try {
            if (running == null) task.run()
            (running ?: task).get()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (failure: java.util.concurrent.ExecutionException) {
            XposedCompat.logW("[ImageOriginalUrlPolicy] cache preparation failed: " + failure.cause?.javaClass?.simpleName)
            false
        } finally {
            if (running == null) pendingDownloads.remove(key, task)
        }
    }

    fun downloadVerifiedImageToFile(url: String, targetFile: File): Boolean {
        if (!isHttpUrl(url)) return false
        val parentDir = targetFile.parentFile ?: return false
        if (!parentDir.mkdirs() && !parentDir.isDirectory) return false
        val tempFile = File(parentDir, "${targetFile.name}.${System.nanoTime()}.tmp")
        var moved = false
        try {
            when (downloadUrlToFileInternal(url, tempFile)) {
                DownloadStatus.DEFINITIVE_HTTP_REJECT -> {
                    if (hasWqTransform(url).not()) {
                        markRejectedHighQualityUrl(url)
                    }
                    return false
                }
                DownloadStatus.TRANSIENT_FAILURE -> return false
                DownloadStatus.OK -> Unit
            }
            if (!isValidImageFile(tempFile)) {
                if (tempFile.length() > 0L && !hasWqTransform(url)) {
                    markRejectedHighQualityUrl(url)
                }
                return false
            }
            // Both paths are in the same directory. A failed rename must leave the previous image intact.
            moved = tempFile.renameTo(targetFile)
            return moved
        } catch (failure: Throwable) {
            XposedCompat.logW("[ImageOriginalUrlPolicy] download failed: ${failure.javaClass.simpleName}")
            return false
        } finally {
            if (!moved && tempFile.exists()) {
                runCatching { tempFile.delete() }
            }
        }
    }

    private fun downloadUrlToFileInternal(url: String, outputFile: File): DownloadStatus {
        val connection = URL(url).openConnection()
        try {
            if (connection is HttpURLConnection) {
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = true
                connection.requestMethod = "GET"
                val code = connection.responseCode
                if (code in 400..499 && code != 408 && code != 429) {
                    return DownloadStatus.DEFINITIVE_HTTP_REJECT
                }
                if (code !in 200..299) {
                    return DownloadStatus.TRANSIENT_FAILURE
                }
            }
            var totalBytes = 0L
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            connection.getInputStream().use { input ->
                FileOutputStream(outputFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        totalBytes += read
                        if (totalBytes > MAX_DOWNLOAD_BYTES) {
                            return DownloadStatus.TRANSIENT_FAILURE
                        }
                        output.write(buffer, 0, read)
                    }
                    output.fd.sync()
                }
            }
            return if (totalBytes > 0L) DownloadStatus.OK else DownloadStatus.TRANSIENT_FAILURE
        } finally {
            if (connection is HttpURLConnection) {
                connection.disconnect()
            }
        }
    }

    private fun hasWqPathTransform(baseUrl: String): Boolean {
        val match = FORUM_SIGN_TRANSFORM_REGEX.matchEntire(baseUrl) ?: return false
        val decodedSegment = decodeTransformDelimiters(match.groupValues[2])
        return WQ_SEGMENT_DIRECTIVE_REGEX.containsMatchIn(decodedSegment)
    }

    private fun stripWqPathTransform(baseUrl: String): String {
        val match = FORUM_SIGN_TRANSFORM_REGEX.matchEntire(baseUrl) ?: return baseUrl
        val decodedSegment = decodeTransformDelimiters(match.groupValues[2])
        if (!WQ_SEGMENT_DIRECTIVE_REGEX.containsMatchIn(decodedSegment)) return baseUrl
        return "${match.groupValues[1]}pic/item/${match.groupValues[3]}"
    }

    private fun hasWqQueryParam(query: String): Boolean {
        if (query.isEmpty()) return false
        return query.split('&').any { pair ->
            val key = pair.substringBefore('=').lowercase(Locale.ROOT)
            key in WQ_QUERY_KEYS
        }
    }

    private fun stripWqQueryParams(query: String): String {
        if (query.isEmpty()) return ""
        return query.split('&')
            .filter { pair ->
                if (pair.isEmpty()) return@filter false
                val key = pair.substringBefore('=').lowercase(Locale.ROOT)
                key !in WQ_QUERY_KEYS
            }
            .joinToString("&")
    }

    private fun decodeTransformDelimiters(segment: String): String {
        return segment
            .replace("%3d", "=", ignoreCase = true)
            .replace("%3b", ";", ignoreCase = true)
            .replace("%2c", ",", ignoreCase = true)
            .replace("%26", "&", ignoreCase = true)
    }
}
