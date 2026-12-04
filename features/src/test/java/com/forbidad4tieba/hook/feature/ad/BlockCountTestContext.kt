package com.forbidad4tieba.hook.feature.ad

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.forbidad4tieba.hook.config.ConfigManager
import com.forbidad4tieba.hook.config.TestPreferences
import sun.misc.Unsafe

internal class BlockCountTestContext private constructor() : ContextWrapper(null) {
    lateinit var preferences: TestPreferences<Long>

    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
        check(name == ConfigManager.MODULE_STATE_PREFS_NAME)
        return preferences.prefs
    }

    companion object {
        fun create(): BlockCountTestContext {
            val field = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
            return ((field.get(null) as Unsafe).allocateInstance(BlockCountTestContext::class.java)
                as BlockCountTestContext).apply {
                preferences = TestPreferences(mutableMapOf(), readMethods = setOf("getLong"),
                    editorMethods = setOf("putLong", "commit", "apply"))
            }
        }
    }
}
