package com.forbidad4tieba.hook.feature.ui

internal object NativeOfflineArchivePathPolicy {
    const val ROOT_DIR_NAME = "offline_threads"
    const val LIBRARY_DIR = "library"
    private const val BLOBS_DIR = "blobs"
    private const val IMAGES_DIR = "images"
    enum class PhotoBlob(val suffix: String) {
        DISPLAY(""),
        ORIGINAL(".orig"),
        PREVIEW(".prev"),
        GALLERY(".gallery"),
    }
    private val IDENTIFIER_PATTERN = Regex("[1-9][0-9]{0,23}")
    private val SHARD_PATTERN = Regex("[0-9a-f]{2}")
    private val imageSuffixes = PhotoBlob.entries.joinToString("|") { Regex.escape(it.suffix) }
    private val IMAGE_FILE_PATTERN = Regex("([0-9a-f]{64})(?:$imageSuffixes)\\.(jpg|png|gif|webp)")
    private val MEDIA_KEY_PATTERN = Regex("[0-9a-f]{64}")

    fun imageBaseRelativePath(key: String, blob: PhotoBlob): String =
        "$BLOBS_DIR/$IMAGES_DIR/${key.take(2)}/$key${blob.suffix}"

    fun isHashKey(key: String): Boolean = MEDIA_KEY_PATTERN.matches(key)

    fun ownsPhotoPath(appDataDir: String, path: String): Boolean {
        return ownsArchiveBlobPath(appDataDir, path)
    }

    private fun ownsArchiveBlobPath(appDataDir: String, path: String): Boolean {
        val root = appDataSegments(appDataDir.trimEnd('/', '\\')) ?: return false
        val candidate = appDataSegments(path) ?: return false
        if (candidate.size != root.size + 7) return false
        if (candidate.subList(0, root.size) != root) return false
        if (candidate[root.size] != "no_backup" ||
            candidate[root.size + 1] != ROOT_DIR_NAME ||
            candidate[root.size + 2] != LIBRARY_DIR ||
            candidate[root.size + 3] != BLOBS_DIR ||
            candidate[root.size + 4] != IMAGES_DIR
        ) {
            return false
        }
        val shard = candidate[root.size + 5]
        if (!SHARD_PATTERN.matches(shard)) return false
        val match = IMAGE_FILE_PATTERN.matchEntire(candidate[root.size + 6]) ?: return false
        return match.groupValues[1].startsWith(shard)
    }

    private fun appDataSegments(value: String): List<String>? {
        val segments = absoluteSegments(value) ?: return null
        return if (segments.size >= 3 && segments[0] == "data" && segments[1] == "data") {
            listOf("data", "user", "0") + segments.drop(2)
        } else segments
    }

    private fun absoluteSegments(value: String): List<String>? {
        if (value.isEmpty() || '\u0000' in value) return null
        val normalized = value.replace('\\', '/')
        if (!normalized.startsWith("/")) return null
        if (normalized.length > 1 && normalized.endsWith("/")) return null
        val segments = normalized.substring(1).split('/')
        if (segments.isEmpty() || segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        return segments
    }
}
