package com.forbidad4tieba.hook.config

import android.content.SharedPreferences
import java.lang.reflect.Proxy

/** A strict, test-only store: each caller declares the operations its subject may use. */
internal class TestPreferences<V>(
    val values: Map<String, V>,
    private val readMethods: Set<String> = emptySet(),
    private val editorMethods: Set<String> = emptySet(),
    private val typedDefaults: Boolean = false,
    private val onCommit: () -> Boolean = { true },
    private val onApply: () -> Unit = {},
) {
    var edits = 0
        private set
    var applies = 0
        private set
    var commits = 0
        private set
    val writes: Int get() = applies + commits
    private val listeners = linkedSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    val listenerCount: Int get() = listeners.size

    fun notifyChanged(key: String) {
        listeners.toList().forEach { it.onSharedPreferenceChanged(prefs, key) }
    }

    private fun newEditor(): SharedPreferences.Editor {
        val pending = linkedMapOf<String, V?>()
        var clear = false
        fun publish() {
            val writable = values as MutableMap<String, V>
            if (clear) writable.clear()
            pending.forEach { (key, value) -> if (value == null) writable.remove(key) else writable[key] = value }
            pending.clear()
            clear = false
        }

        return Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
            arrayOf(SharedPreferences.Editor::class.java)) { proxy, method, args ->
            check(method.name in editorMethods) { "Unexpected editor call: ${method.name}" }
            when (method.name) {
                "putBoolean", "putInt", "putLong", "putString", "putStringSet" -> {
                    @Suppress("UNCHECKED_CAST")
                    pending[args!![0] as String] = args[1] as V?
                    proxy
                }
                "remove" -> { pending[args!![0] as String] = null; proxy }
                "clear" -> { clear = true; proxy }
                "apply" -> { publish(); applies++; onApply(); null }
                "commit" -> { publish(); commits++; onCommit() }
                else -> error("Unexpected editor call: ${method.name}")
            }
        } as SharedPreferences.Editor
    }

    val prefs: SharedPreferences = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
        arrayOf(SharedPreferences::class.java)) { _, method, args ->
        when (method.name) {
            "contains" -> values.containsKey(args!![0])
            "edit" -> { check(editorMethods.isNotEmpty()) { "Read-only test preferences" }; edits++; newEditor() }
            "registerOnSharedPreferenceChangeListener" -> {
                listeners += args!![0] as SharedPreferences.OnSharedPreferenceChangeListener
                null
            }
            "unregisterOnSharedPreferenceChangeListener" -> {
                listeners -= args!![0] as SharedPreferences.OnSharedPreferenceChangeListener
                null
            }
            else -> {
                check(method.name in readMethods) { "Unexpected preferences call: ${method.name}" }
                when (method.name) {
                    "getAll" -> values
                    "getBoolean", "getInt", "getLong", "getString", "getStringSet" -> {
                        val value = values[args!![0]]
                        val typed = when (method.name) {
                            "getBoolean" -> value as? Boolean
                            "getInt" -> value as? Int
                            "getLong" -> value as? Long
                            "getStringSet" -> value as? Set<*>
                            else -> value as? String
                        }
                        (if (typedDefaults) typed else value) ?: args[1]
                    }
                    else -> error("Unexpected preferences call: ${method.name}")
                }
            }
        }
    } as SharedPreferences
}
