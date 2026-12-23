package com.forbidad4tieba.hook.feature.ui

/** Successful loads only. The archive worker validates and opens the host cache after saving starts. */
internal class NativeOfflineViewedOriginals {
    data class Entry(
        val imageKey: String,
        val relativeDirectory: String,
        val md5: String,
        val alternateKeys: List<String> = emptyList(),
        val picId: Long? = null,
        val postId: Long? = null,
        val originalSize: Long? = null,
        val matchedBySize: Boolean = false,
        val sourceUrl: String? = null,
    )

    private val entries = LinkedHashMap<String, Entry>()

    @Synchronized
    fun record(entry: Entry): Boolean {
        if (!valid(entry)) return false
        entries.remove(entry.imageKey)
        entries[entry.imageKey] = entry.copy(alternateKeys = entry.alternateKeys.toList())
        if (entries.size > MAX_ENTRIES) entries.remove(entries.keys.first())
        return true
    }

    @Synchronized
    fun read(imageKey: String, picId: Long? = null, postId: Long? = null, originSize: Long? = null): Entry? {
        if (!NativeOfflineArchivePathPolicy.isHashKey(imageKey)) return null
        entries[imageKey]?.let { return it }
        val aliases = entries.values.filter { imageKey in it.alternateKeys }
        if (aliases.isNotEmpty()) return aliases.singleOrNull()
        if (picId != null && picId > 0L) {
            val pictures = entries.values.filter { it.picId == picId }
            if (pictures.isNotEmpty()) return pictures.singleOrNull()
        }
        if (postId == null || postId <= 0 || originSize == null || originSize <= 0) return null
        return entries.values.singleOrNull { it.postId == postId && it.originalSize == originSize }
            ?.copy(matchedBySize = true)
    }

    companion object {
        private const val MAX_ENTRIES = 256
        private val DIRECTORY = Regex("image/(?:[0-9]|1[0-9])")
        private val MD5 = Regex("[a-fA-F0-9]{32}")

        fun valid(entry: Entry): Boolean = NativeOfflineArchivePathPolicy.isHashKey(entry.imageKey) &&
            entry.alternateKeys.size <= 2 && entry.alternateKeys.all(NativeOfflineArchivePathPolicy::isHashKey) &&
            DIRECTORY.matches(entry.relativeDirectory) && MD5.matches(entry.md5) &&
            (entry.picId == null || entry.picId > 0) && (entry.postId == null || entry.postId > 0) &&
            (entry.originalSize == null || entry.originalSize > 0)
    }
}
