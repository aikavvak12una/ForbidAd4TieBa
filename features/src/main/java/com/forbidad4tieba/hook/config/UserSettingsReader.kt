package com.forbidad4tieba.hook.config

import android.content.SharedPreferences

internal object UserSettingsReader {
    fun read(prefs: SharedPreferences): UserSettings = UserSettings(prefs.all)
}

internal fun SharedPreferences.readOnlyValues(): SettingsValues = object : SettingsValues {
    override fun contains(key: String): Boolean = this@readOnlyValues.contains(key)
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = this@readOnlyValues.getBoolean(key, defaultValue)
    override fun getInt(key: String, defaultValue: Int): Int = this@readOnlyValues.getInt(key, defaultValue)
    override fun getString(key: String, defaultValue: String?): String? = this@readOnlyValues.getString(key, defaultValue)
}
