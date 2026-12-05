package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.config.ModuleDataFiles
import com.forbidad4tieba.hook.ui.TiebaAccountIdentity
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONObject
import org.json.JSONTokener

/** Local reading preferences are separate from the shared, exportable archive. */
internal object NativeOfflineReaderPreferences {
    const val ROOT = "native_offline_reader"
    val fontSizes = 85..150
    private val accountKey = Regex("[0-9a-f]{64}")

    @Synchronized
    fun read(root: File, account: String, onFailure: (Exception) -> Unit): Int {
        return try {
            val key = TiebaAccountIdentity.accountIdSha256(account)
            load(root).optInt(key, 100)
        } catch (failure: Exception) {
            onFailure(failure)
            100
        }
    }

    @Synchronized
    fun write(root: File, account: String, percent: Int) {
        require(percent in fontSizes)
        val key = TiebaAccountIdentity.accountIdSha256(account)
        val preferences = load(root)
        if (preferences.optInt(key, 100) == percent) return
        preferences.put(key, percent)
        val file = ModuleDataFiles.resolve(root, "reading.json")
        Files.createDirectories(file.parentFile!!.toPath())
        val temporary = ModuleDataFiles.resolve(root, "reading.json.tmp")
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(preferences.toString().toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            Files.move(temporary.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary.toPath())
        }
    }

    private fun load(root: File): JSONObject {
        val file = ModuleDataFiles.resolve(root, "reading.json")
        if (!file.exists()) return JSONObject()
        check(file.isFile) { "Reading preferences are not a file" }
        val tokens = JSONTokener(file.readText(Charsets.UTF_8))
        val preferences = tokens.nextValue() as? JSONObject ?: error("Invalid reading preferences")
        require(tokens.nextClean() == '\u0000') { "Trailing reading preference data" }
        preferences.keys().forEach { key ->
            val value = preferences.get(key)
            require(accountKey.matches(key) && value is Int && value in fontSizes) {
                "Invalid reading preference entry"
            }
        }
        return preferences
    }
}
