package com.forbidad4tieba.hook.ui.about

import android.content.Context
import com.forbidad4tieba.hook.contracts.BuildIdentity
import com.forbidad4tieba.hook.contracts.ModuleDataPaths
import com.forbidad4tieba.hook.core.XposedCompat
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

internal data class AboutDocument(
    val payload: AboutPayload,
    val source: String,
    val url: String,
    val bytes: Int,
    val elapsedMs: Long,
    val cacheAgeMs: Long,
)

internal sealed class ManifestSyncResult {
    data class Updated(val document: AboutDocument) : ManifestSyncResult()
    data class NotModified(val document: AboutDocument, val url: String, val elapsedMs: Long) : ManifestSyncResult()
    data class Failed(val cached: AboutDocument?) : ManifestSyncResult()
}

internal data class ManifestCacheMeta(
    val preferredSourceIndex: Int = 0,
    val cachedRevision: Long = 0L,
    val etags: Map<String, String> = emptyMap(),
) {
    fun toJson(): JSONObject {
        val etagsObj = JSONObject()
        for ((url, etag) in etags) {
            if (url.isNotBlank() && etag.isNotBlank()) etagsObj.put(url, etag)
        }
        return JSONObject()
            .put("preferredSourceIndex", preferredSourceIndex)
            .put("cachedRevision", cachedRevision)
            .put("etags", etagsObj)
    }

    companion object {
        fun fromJson(raw: String): ManifestCacheMeta {
            return try {
                val root = JSONObject(raw)
                val etagsObj = root.optJSONObject("etags")
                val etags = LinkedHashMap<String, String>()
                if (etagsObj != null) {
                    val keys = etagsObj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = etagsObj.optString(key, "").trim()
                        if (key.isNotBlank() && value.isNotEmpty()) etags[key] = value
                    }
                }
                ManifestCacheMeta(
                    preferredSourceIndex = root.optInt("preferredSourceIndex", 0).coerceAtLeast(0),
                    cachedRevision = root.optLong("cachedRevision", 0L).coerceAtLeast(0L),
                    etags = etags,
                )
            } catch (_: Throwable) {
                ManifestCacheMeta()
            }
        }
    }
}

internal object ManifestSourceSelection {
    /**
     * Tries the last working sticky source first indefinitely; on failure, falls back through
     * the remaining sources in strict priority order `[0, 1, ...]`.
     */
    fun attemptOrder(
        sourceCount: Int,
        preferredIndex: Int,
    ): List<Int> {
        if (sourceCount <= 0) return emptyList()
        val priorityOrder = (0 until sourceCount).toList()
        if (preferredIndex !in 1 until sourceCount) return priorityOrder
        return buildList(sourceCount) {
            add(preferredIndex)
            for (index in priorityOrder) {
                if (index != preferredIndex) add(index)
            }
        }
    }
}

/** Includes a cached miss so startup reads and settings opens share one verified disk read. */
internal class AboutStartupCache {
    private class Loaded(val document: AboutDocument?)
    @Volatile private var loaded: Loaded? = null

    fun getOrRead(read: () -> AboutDocument?): AboutDocument? {
        loaded?.let { return it.document }
        return synchronized(this) {
            (loaded ?: Loaded(read()).also { loaded = it }).document
        }
    }

    fun publish(document: AboutDocument) = synchronized(this) { loaded = Loaded(document) }
}

internal object AboutPayloadReader {
    const val MAX_BYTES = 1024 * 1024
    data class Text(val value: String, val bytes: Int)

    /** Enforces the byte limit even for chunked responses or a misleading Content-Length. */
    fun read(input: InputStream, maxBytes: Int = MAX_BYTES): Text {
        require(maxBytes > 0)
        val output = ByteArrayOutputStream(minOf(maxBytes, 8192))
        val buffer = ByteArray(minOf(maxBytes, 8192))
        var total = 0
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, maxBytes - total + 1))
            if (count < 0) break
            if (count == 0) continue
            total += count
            if (total > maxBytes) throw IOException("about payload exceeds $maxBytes bytes")
            output.write(buffer, 0, count)
        }
        return Text(output.toString(Charsets.UTF_8.name()).trim(), total)
    }
}

internal object AboutInfoRepository {
    private const val CACHE_DIR_NAME = ModuleDataPaths.ABOUT_DIRECTORY
    private const val CACHE_FILE_NAME = "manifest_cache.json"
    private const val META_FILE_NAME = "manifest_meta.json"
    private const val CONNECT_TIMEOUT_MS = 5000
    private const val READ_TIMEOUT_MS = 5000
    private val startupCache = AboutStartupCache()

    // Source priority order: fastly.jsdelivr.net -> GitHub -> Cloudflare custom subdomain.
    private val sourceUrls = listOf(
        "https://fastly.jsdelivr.net/gh/aikavvak12una/ForbidAd4TieBa@main/manifest.json",
        "https://raw.githubusercontent.com/aikavvak12una/ForbidAd4TieBa/refs/heads/main/manifest.json",
        "https://fa4tb.1937773.xyz/manifest.json",
    )

    fun cached(context: Context): AboutDocument? = startupCache.getOrRead { readDisk(context) }

    fun sync(context: Context): ManifestSyncResult {
        val cachedDoc = cached(context)
        val meta = readMeta(context)
        val order = ManifestSourceSelection.attemptOrder(
            sourceCount = sourceUrls.size,
            preferredIndex = meta.preferredSourceIndex,
        )

        for (index in order) {
            val url = sourceUrls[index]
            val start = System.currentTimeMillis()
            var connection: HttpURLConnection? = null
            try {
                val storedEtag = if (cachedDoc != null) meta.etags[url]?.takeIf { it.isNotBlank() } else null
                connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    useCaches = false
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "TBHook/${BuildIdentity.current.versionName}")
                    if (storedEtag != null) {
                        setRequestProperty("If-None-Match", storedEtag)
                    }
                }
                val code = connection.responseCode
                val elapsedMs = System.currentTimeMillis() - start

                if (code == HttpURLConnection.HTTP_NOT_MODIFIED && cachedDoc != null) {
                    val refreshedEtag = connection.getHeaderField("ETag")?.trim()?.ifEmpty { null }
                    val updatedMeta = updatedMetaForSuccess(
                        previous = meta,
                        sourceIndex = index,
                        url = url,
                        etag = refreshedEtag ?: storedEtag,
                        revision = cachedDoc.payload.revision,
                    )
                    if (updatedMeta != meta) {
                        writeMeta(context, updatedMeta)
                    }
                    XposedCompat.logD { "[AboutInfo] manifest 304 Not Modified: url=$url elapsedMs=$elapsedMs" }
                    return ManifestSyncResult.NotModified(cachedDoc, url, elapsedMs)
                }

                if (code !in 200..299) {
                    XposedCompat.logW("[AboutInfo] manifest fetch failed: url=$url code=$code elapsedMs=$elapsedMs")
                    continue
                }
                if (connection.contentLengthLong > AboutPayloadReader.MAX_BYTES) {
                    throw IOException("manifest Content-Length exceeds ${AboutPayloadReader.MAX_BYTES} bytes")
                }

                val text = connection.inputStream.use { AboutPayloadReader.read(it) }
                val verifiedPayloadJson = ManifestSignatureVerifier.verifyEnvelope(text.value) ?: continue
                val payload = AboutPayloadParser.parse(verifiedPayloadJson) ?: continue

                val responseEtag = connection.getHeaderField("ETag")?.trim()?.ifEmpty { null }
                if (cachedDoc != null) {
                    if (payload.revision < cachedDoc.payload.revision) {
                        XposedCompat.logW(
                            "[AboutInfo] manifest mirror stale: url=$url revision=${payload.revision} " +
                                "< cached=${cachedDoc.payload.revision}, trying next source",
                        )
                        continue
                    }
                    if (payload.revision == cachedDoc.payload.revision) {
                        val updatedMeta = updatedMetaForSuccess(
                            previous = meta,
                            sourceIndex = index,
                            url = url,
                            etag = responseEtag ?: storedEtag,
                            revision = cachedDoc.payload.revision,
                        )
                        if (updatedMeta != meta) {
                            writeMeta(context, updatedMeta)
                        }
                        val totalElapsedMs = System.currentTimeMillis() - start
                        XposedCompat.logD {
                            "[AboutInfo] manifest unchanged revision=${payload.revision}: url=$url elapsedMs=$totalElapsedMs"
                        }
                        return ManifestSyncResult.NotModified(cachedDoc, url, totalElapsedMs)
                    }
                }

                val document = AboutDocument(
                    payload = payload,
                    source = "remote",
                    url = url,
                    bytes = text.bytes,
                    elapsedMs = System.currentTimeMillis() - start,
                    cacheAgeMs = -1L,
                )
                writeDiskAtomic(cacheFile(context), text.value, "manifest cache ($url)")
                val updatedMeta = updatedMetaForSuccess(
                    previous = meta,
                    sourceIndex = index,
                    url = url,
                    etag = responseEtag,
                    revision = payload.revision,
                )
                writeMeta(context, updatedMeta)
                startupCache.publish(document)
                return ManifestSyncResult.Updated(document)
            } catch (failure: Throwable) {
                XposedCompat.logW(
                    "[AboutInfo] manifest fetch exception: url=$url elapsedMs=${System.currentTimeMillis() - start} " +
                        "msg=${failure.message}",
                )
            } finally {
                connection?.disconnect()
            }
        }
        return ManifestSyncResult.Failed(cachedDoc)
    }

    internal fun updatedMetaForSuccess(
        previous: ManifestCacheMeta,
        sourceIndex: Int,
        url: String,
        etag: String?,
        revision: Long,
    ): ManifestCacheMeta {
        val nextEtags = if (revision != previous.cachedRevision) {
            LinkedHashMap<String, String>()
        } else {
            LinkedHashMap(previous.etags)
        }
        if (!etag.isNullOrBlank()) {
            nextEtags[url] = etag
        }
        return ManifestCacheMeta(
            preferredSourceIndex = sourceIndex,
            cachedRevision = revision,
            etags = nextEtags,
        )
    }

    private fun readDisk(context: Context): AboutDocument? {
        val start = System.currentTimeMillis()
        return try {
            val file = cacheFile(context)
            if (!file.isFile) return null
            if (file.length() > AboutPayloadReader.MAX_BYTES) throw IOException("manifest cache exceeds byte limit")
            val text = file.inputStream().use { AboutPayloadReader.read(it) }
            val verifiedPayloadJson = ManifestSignatureVerifier.verifyEnvelope(text.value) ?: return null
            val payload = AboutPayloadParser.parse(verifiedPayloadJson) ?: return null
            AboutDocument(
                payload = payload,
                source = "cache",
                url = "cache",
                bytes = text.bytes,
                elapsedMs = System.currentTimeMillis() - start,
                cacheAgeMs = (System.currentTimeMillis() - file.lastModified()).coerceAtLeast(0L),
            )
        } catch (failure: Throwable) {
            XposedCompat.logW("[AboutInfo] manifest cache read exception: ${failure.message}")
            null
        }
    }

    private fun readMeta(context: Context): ManifestCacheMeta {
        return try {
            val file = metaFile(context)
            if (!file.isFile || file.length() > 64 * 1024) return ManifestCacheMeta()
            ManifestCacheMeta.fromJson(file.readText(Charsets.UTF_8))
        } catch (_: Throwable) {
            ManifestCacheMeta()
        }
    }

    private fun writeMeta(context: Context, meta: ManifestCacheMeta) {
        writeDiskAtomic(metaFile(context), meta.toJson().toString(), "manifest meta")
    }

    private fun writeDiskAtomic(file: File, text: String, label: String) {
        var temporary: File? = null
        try {
            val parent = file.parentFile
            if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
                throw IOException("mkdirs")
            }
            val output = File(parent, "${file.name}.tmp")
            temporary = output
            output.writeText(text, Charsets.UTF_8)
            if (!output.renameTo(file)) {
                throw IOException("rename")
            }
            XposedCompat.logD { "[AboutInfo] updated $label" }
        } catch (failure: Throwable) {
            runCatching { temporary?.delete() }.onFailure { cleanup ->
                XposedCompat.logD { "[AboutInfo] temporary cleanup failed ($label): ${cleanup.message}" }
            }
            XposedCompat.logW("[AboutInfo] write failed ($label): ${failure.message}")
        }
    }

    private fun cacheFile(context: Context) = File(File(context.filesDir, CACHE_DIR_NAME), CACHE_FILE_NAME)

    private fun metaFile(context: Context) = File(File(context.filesDir, CACHE_DIR_NAME), META_FILE_NAME)
}
