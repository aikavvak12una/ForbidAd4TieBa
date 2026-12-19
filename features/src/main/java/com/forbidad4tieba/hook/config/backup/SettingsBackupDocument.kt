package com.forbidad4tieba.hook.config.backup

import com.forbidad4tieba.hook.config.BackupPreferences
import com.forbidad4tieba.hook.feature.ad.BlockCountStats
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import org.json.JSONObject
import org.json.JSONTokener

internal data class SettingsBackupDocument(
    val settings: Map<String, Any?>,
    val blockCounts: BlockCountStats.Snapshot?,
) {
    fun encode(): String = JSONObject()
        .put("format", FORMAT)
        .put("settings", JSONObject().apply {
            settings.forEach { (key, value) -> put(key, value ?: JSONObject.NULL) }
        })
        .apply {
            blockCounts?.let { counts ->
                put("blockCounts", JSONObject().put("ad", counts.adCount).put("customPost", counts.customPostCount))
            }
        }
        .toString(2)

    fun encodeBytes(): ByteArray = encode().toByteArray(Charsets.UTF_8).also { checkSize(it.size) }

    class TooLargeException : IllegalArgumentException("Backup is too large")

    companion object {
        private const val FORMAT = "FA4TB"
        const val MAX_BYTES = 2 * 1024 * 1024

        fun checkSize(bytes: Int) {
            if (bytes > MAX_BYTES) throw TooLargeException()
        }

        fun read(input: InputStream): SettingsBackupDocument {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                checkSize(output.size() + count)
                output.write(buffer, 0, count)
            }
            return decode(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(output.toByteArray())).toString())
        }

        internal fun decode(text: String): SettingsBackupDocument {
            val tokens = JSONTokener(text)
            val root = tokens.nextValue() as? JSONObject ?: error("Invalid backup document")
            require(tokens.nextClean() == '\u0000' && root.opt("format") == FORMAT) { "Invalid backup format" }
            val settings = root.getJSONObject("settings")
            val recognized = BackupPreferences.recognize(settings.keys().asSequence()) { key ->
                settings.get(key).takeUnless { it === JSONObject.NULL }
            }
            val counts = if (root.has("blockCounts")) root.getJSONObject("blockCounts") else null
            return SettingsBackupDocument(recognized, counts?.let(::readCounts))
        }

        private fun readCounts(json: JSONObject): BlockCountStats.Snapshot = BlockCountStats.Snapshot(
            count(json.get("ad")), count(json.get("customPost")),
        )

        private fun count(value: Any): Long {
            val count = when (value) {
                is Int -> value.toLong()
                is Long -> value
                else -> error("Invalid block count type")
            }
            require(count >= 0) { "Negative block count" }
            return count
        }
    }
}
