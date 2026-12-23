package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.feature.shared.ImageOriginalUrlPolicy
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import javax.net.ssl.HttpsURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import com.forbidad4tieba.hook.utils.toLowerHex

internal object NativeOfflineTrialImageFiles {
    private const val MAX_URL_LENGTH = 4_096
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 10_000
    const val AVATAR_TIMEOUT_MS = 2_500
    private const val BUFFER_BYTES = 16 * 1024
    private const val IMAGE_HEADER_BYTES = 12
    private const val WRITE_PREFIX = ".tbhook-image-"
    private const val WRITE_SUFFIX = ".tmp"

    private val allowedHosts = setOf(
        "hiphotos.baidu.com",
        "imgsa.baidu.com",
        "imgsrc.baidu.com",
        "tiebapic.baidu.com",
    )
    private const val AVATAR_CACHE_HOST = "tb.himg.baidu.com"
    private const val AVATAR_HTTPS_HOST = "himg.bdimg.com"
    private const val PORTRAIT_SMALL = "/sys/portraitn/item/"
    private const val PORTRAIT_LARGE = "/sys/portrait/item/"
    private val avatarHosts = setOf(AVATAR_CACHE_HOST, AVATAR_HTTPS_HOST)
    private val barePortrait = Regex("[A-Za-z0-9_.-]{1,256}")

    private val pngSignature = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    fun previewCacheSources(url: String): List<String> {
        val uri = approvedHttpsUri(url) ?: return emptyList()
        val base = url.substringBefore('#').substringBefore('?')
        // Tieba's rich-text renderer requests the WebP variant with the same signed CDN path.
        if (uri.host.equals("tiebapic.baidu.com", ignoreCase = true) &&
            uri.rawPath.startsWith("/forum/") && base.endsWith(".jpg")
        ) {
            return listOf(url, base.removeSuffix(".jpg") + ".webp" + url.substring(base.length))
        }
        return listOf(url)
    }

    fun avatarKey(url: String): String? {
        val uri = avatarUri(url) ?: avatarUrl(url)?.let(::avatarUri) ?: return null
        val portrait = portraitIdentity(uri) ?: return null
        return MessageDigest.getInstance("SHA-256").digest(portrait.toByteArray()).toLowerHex()
    }

    fun avatarUrl(portrait: String): String? {
        if (portrait.length > MAX_URL_LENGTH) return null
        val value = runCatching { URI(portrait) }.getOrNull() ?: return null
        if (value.rawFragment != null) return null
        if (value.isAbsolute) return avatarUri(portrait)?.let(::avatarDownloadUrl)
        if (value.rawAuthority != null || !validPortrait(value.path)) return null
        return avatarUri("https://$AVATAR_HTTPS_HOST$PORTRAIT_SMALL$portrait")?.let(::avatarDownloadUrl)
    }

    fun avatarCacheSources(url: String): List<String> {
        val exact = avatarUri(url)
        val uri = exact ?: avatarUrl(url)?.let(::avatarUri) ?: return emptyList()
        val portrait = portraitIdentity(uri) ?: return emptyList()
        return buildSet {
            add(if (exact != null) url else uri.toASCIIString())
            for (suffix in listOf(querySuffix(uri), "").distinct()) {
                for (host in avatarHosts) for (scheme in listOf("http", "https")) {
                    for (prefix in listOf(PORTRAIT_SMALL, PORTRAIT_LARGE)) add("$scheme://$host$prefix$portrait$suffix")
                }
            }
        }.toList()
    }

    private fun avatarUri(url: String): URI? = approvedHttpsUri(url, avatarHosts)?.takeIf {
        it.rawFragment == null && portraitIdentity(it) != null
    }

    private fun avatarDownloadUrl(uri: URI): String = "https://$AVATAR_HTTPS_HOST${uri.rawPath}${querySuffix(uri)}"

    private fun querySuffix(uri: URI): String = uri.rawQuery?.let { "?$it" }.orEmpty()

    private fun validPortrait(value: String?): Boolean = value != null && barePortrait.matches(value) && value != "." && value != ".."

    private fun portraitIdentity(uri: URI): String? {
        val path = uri.path ?: return null
        val prefix = when {
            path.startsWith(PORTRAIT_SMALL) -> PORTRAIT_SMALL
            path.startsWith(PORTRAIT_LARGE) -> PORTRAIT_LARGE
            else -> return null
        }
        return path.removePrefix(prefix).takeIf(::validPortrait)
    }

    fun download(url: String, destination: File, maxBytes: Long, deadlineNanos: Long): Boolean =
        download(approvedHttpsUri(url), destination, maxBytes, deadlineNanos)

    fun downloadWithExtension(
        url: String, destinationBase: File, maxBytes: Long, deadlineNanos: Long, staging: File,
        reuseIdentical: List<File> = emptyList(),
    ): Pair<File, String>? = downloadWithExtension(approvedHttpsUri(url), destinationBase, maxBytes, deadlineNanos, staging,
        reuseIdentical = reuseIdentical)

    fun downloadAvatar(url: String, destination: File, maxBytes: Long, deadlineNanos: Long): Boolean =
        download(avatarUri(url)?.let { URI(avatarDownloadUrl(it)) }, destination, maxBytes, deadlineNanos,
            AVATAR_TIMEOUT_MS, AVATAR_TIMEOUT_MS)

    fun downloadAvatarWithExtension(
        url: String, destinationBase: File, maxBytes: Long, deadlineNanos: Long, staging: File,
    ): Pair<File, String>? =
        downloadWithExtension(
            avatarUri(url)?.let { URI(avatarDownloadUrl(it)) },
            destinationBase,
            maxBytes,
            deadlineNanos,
            staging,
            AVATAR_TIMEOUT_MS,
            AVATAR_TIMEOUT_MS,
        )

    private fun download(
        target: URI?,
        destination: File,
        maxBytes: Long,
        deadlineNanos: Long,
        connectTimeout: Int = CONNECT_TIMEOUT_MS,
        readTimeout: Int = READ_TIMEOUT_MS,
    ): Boolean {
        return downloadInternal(target, maxBytes, deadlineNanos, connectTimeout, readTimeout) { stream ->
            copy(stream, destination, maxBytes, deadlineNanos)
        } == true
    }

    private fun downloadWithExtension(
        target: URI?,
        destinationBase: File,
        maxBytes: Long,
        deadlineNanos: Long,
        staging: File,
        connectTimeout: Int = CONNECT_TIMEOUT_MS,
        readTimeout: Int = READ_TIMEOUT_MS,
        reuseIdentical: List<File> = emptyList(),
    ): Pair<File, String>? {
        return downloadInternal(target, maxBytes, deadlineNanos, connectTimeout, readTimeout) { stream ->
            copyWithExtension(stream, destinationBase, maxBytes, deadlineNanos, staging, reuseIdentical)
        }
    }

    private inline fun <T> downloadInternal(
        target: URI?,
        maxBytes: Long,
        deadlineNanos: Long,
        connectTimeout: Int,
        readTimeout: Int,
        consume: (InputStream) -> T?,
    ): T? {
        var connection: HttpsURLConnection? = null
        return try {
            if (target == null || maxBytes <= 0L || !hasTime(deadlineNanos)) return null
            val opened = target.toURL().openConnection() as? HttpsURLConnection ?: return null
            connection = opened
            opened.requestMethod = "GET"
            opened.instanceFollowRedirects = false
            opened.useCaches = false
            opened.connectTimeout = boundedTimeoutMillis(deadlineNanos, connectTimeout) ?: return null
            opened.readTimeout = boundedTimeoutMillis(deadlineNanos, readTimeout) ?: return null
            opened.connect()
            if (!hasTime(deadlineNanos)) return null
            opened.readTimeout = boundedTimeoutMillis(deadlineNanos, readTimeout) ?: return null
            if (opened.responseCode !in 200..299) return null
            if (!hasTime(deadlineNanos)) return null
            val length = opened.contentLengthLong
            if (length > maxBytes) return null
            opened.readTimeout = boundedTimeoutMillis(deadlineNanos, readTimeout) ?: return null
            consume(opened.inputStream)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    fun copy(source: InputStream, destination: File, maxBytes: Long, deadlineNanos: Long): Boolean {
        val parent = destination.absoluteFile.parentFile
        return copyInternal(source, parent, maxBytes, deadlineNanos, parent) { _ ->
            destination.absoluteFile
        } != null
    }

    fun copyWithExtension(
        source: InputStream, destinationBase: File, maxBytes: Long, deadlineNanos: Long, staging: File,
        reuseIdentical: List<File> = emptyList(),
    ): Pair<File, String>? {
        val parent = destinationBase.absoluteFile.parentFile
        return copyInternal(source, parent, maxBytes, deadlineNanos, staging, reuseIdentical) { ext ->
            File(parent, "${destinationBase.name}.$ext")
        }
    }

    fun writeBytesWithExtension(bytes: ByteArray, destinationBase: File, maxBytes: Long, staging: File): Pair<File, String>? {
        if (bytes.isEmpty() || bytes.size.toLong() > maxBytes) return null
        val ext = detectExtension(bytes, bytes.size, bytes.size.toLong()) ?: return null
        val parent = destinationBase.absoluteFile.parentFile ?: return null
        if (!parent.isDirectory && !parent.mkdirs()) return null
        var temporary: File? = null
        var committed = false
        return try {
            val tempPath = Files.createTempFile(Files.createDirectories(staging.toPath()), WRITE_PREFIX, WRITE_SUFFIX)
            val tempFile = tempPath.toFile()
            temporary = tempFile
            FileOutputStream(tempFile).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            val outputFile = File(parent, "${destinationBase.name}.$ext")
            Files.move(
                tempPath,
                outputFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            committed = true
            outputFile to ext
        } catch (_: Exception) {
            null
        } finally {
            if (!committed) {
                runCatching { temporary?.let { Files.deleteIfExists(it.toPath()) } }
            }
        }
    }

    private inline fun copyInternal(
        source: InputStream,
        parent: File?,
        maxBytes: Long,
        deadlineNanos: Long,
        staging: File?,
        reuseIdentical: List<File> = emptyList(),
        targetForExtension: (String) -> File,
    ): Pair<File, String>? {
        var temporary: File? = null
        var committed = false
        return try {
            if (parent == null || staging == null || maxBytes <= 0L || !hasTime(deadlineNanos)) return null
            if (!parent.isDirectory && !parent.mkdirs()) return null
            val path = Files.createTempFile(Files.createDirectories(staging.toPath()), WRITE_PREFIX, WRITE_SUFFIX)
            val tempFile = path.toFile()
            temporary = tempFile
            val header = ByteArray(IMAGE_HEADER_BYTES)
            var headerSize = 0
            var total = 0L
            val ext = FileOutputStream(tempFile).use { output ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    if (!hasTime(deadlineNanos)) return null
                    val count = source.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    if (count > maxBytes - total) return null
                    if (headerSize < header.size) {
                        val copied = minOf(count, header.size - headerSize)
                        buffer.copyInto(header, headerSize, 0, copied)
                        headerSize += copied
                    }
                    output.write(buffer, 0, count)
                    total += count
                }
                output.flush()
                if (!hasTime(deadlineNanos)) return null
                val format = detectExtension(header, headerSize, total) ?: return null
                if (ImageOriginalUrlPolicy.isKnownPlaceholderImage(tempFile)) return null
                reuseIdentical.firstOrNull { matchesBlob(tempFile, it, total, deadlineNanos) }?.let { return it to format }
                if (!hasTime(deadlineNanos)) return null
                output.fd.sync()
                format
            }
            if (!hasTime(deadlineNanos)) return null
            val outputFile = targetForExtension(ext)
            if (outputFile.isDirectory) return null
            Files.move(
                path,
                outputFile.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
            committed = true
            outputFile to ext
        } catch (_: Exception) {
            null
        } finally {
            runCatching { source.close() }
            if (!committed) {
                runCatching { temporary?.let { Files.deleteIfExists(it.toPath()) } }
            }
        }
    }

    private fun matchesBlob(staged: File, existing: File, size: Long, deadlineNanos: Long): Boolean {
        return try {
            val existingPath = existing.toPath()
            if (existing.length() != size || !Files.isRegularFile(existingPath, LinkOption.NOFOLLOW_LINKS) ||
                !hasTime(deadlineNanos)
            ) return false
            DataInputStream(staged.inputStream()).use { incoming ->
                DataInputStream(existing.inputStream()).use { saved ->
                    val incomingBytes = ByteArray(BUFFER_BYTES)
                    val savedBytes = ByteArray(BUFFER_BYTES)
                    var remaining = size
                    while (remaining > 0) {
                        if (!hasTime(deadlineNanos)) return false
                        val count = minOf(remaining, BUFFER_BYTES.toLong()).toInt()
                        incoming.readFully(incomingBytes, 0, count)
                        saved.readFully(savedBytes, 0, count)
                        if (!incomingBytes.contentEquals(savedBytes)) return false
                        remaining -= count
                    }
                }
            }
            hasTime(deadlineNanos)
        } catch (_: Exception) {
            false
        }
    }

    fun discardExpiredWrites(staging: File, cutoff: Long) {
        staging.listFiles { _, name -> name.startsWith(WRITE_PREFIX) && name.endsWith(WRITE_SUFFIX) }?.forEach { entry ->
            if (Files.isRegularFile(entry.toPath(), LinkOption.NOFOLLOW_LINKS) && entry.lastModified() < cutoff) {
                runCatching { Files.deleteIfExists(entry.toPath()) }
            }
        }
    }

    private fun approvedHttpsUri(url: String, hosts: Set<String> = allowedHosts): URI? {
        if (url.isEmpty() || url.length > MAX_URL_LENGTH) return null
        val parsed = runCatching { URI(url) }.getOrNull() ?: return null
        if (parsed.isOpaque || parsed.rawUserInfo != null || parsed.port != -1) return null
        val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = parsed.host?.lowercase(Locale.ROOT) ?: return null
        if (host !in hosts) return null
        if (parsed.rawAuthority?.equals(host, ignoreCase = true) != true) return null
        val ascii = parsed.toASCIIString()
        if (ascii.length > MAX_URL_LENGTH) return null
        if (scheme == "https") return runCatching { URI(ascii) }.getOrNull()
        val colon = ascii.indexOf(':')
        if (colon <= 0) return null
        val upgraded = "https" + ascii.substring(colon)
        if (upgraded.length > MAX_URL_LENGTH) return null
        return runCatching { URI(upgraded) }.getOrNull()
    }

    fun detectExtension(header: ByteArray, size: Int, total: Long): String? {
        if (total <= 0L || size <= 0) return null
        if (size >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
        ) {
            return "jpg"
        }
        if (size >= pngSignature.size &&
            pngSignature.indices.all { header[it] == pngSignature[it] }
        ) {
            return "png"
        }
        if (size >= 6 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte() &&
            (header[4] == '7'.code.toByte() || header[4] == '9'.code.toByte()) &&
            header[5] == 'a'.code.toByte()
        ) {
            return "gif"
        }
        if (size >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() &&
            header[11] == 'P'.code.toByte()
        ) {
            return "webp"
        }
        return null
    }

    private fun hasTime(deadlineNanos: Long): Boolean = deadlineNanos - System.nanoTime() > 0L

    private fun boundedTimeoutMillis(deadlineNanos: Long, capMillis: Int): Int? {
        val remainingNanos = deadlineNanos - System.nanoTime()
        if (remainingNanos <= 0L) return null
        val wholeMillis = remainingNanos / 1_000_000L
        val remainingMillis = if (remainingNanos % 1_000_000L == 0L) wholeMillis else wholeMillis + 1L
        return minOf(remainingMillis, capMillis.toLong()).coerceAtLeast(1L).toInt()
    }
}
