package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.config.backup.SettingsBackupDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeOfflineReaderPreferencesTest {
    @Test
    fun readingNormalizesMissingAndOutOfRangeValues() {
        assertEquals(100, NativeOfflineReaderPreferences.readFontScalePercent(UserSettings(emptyMap<String, Any?>())))
        assertEquals(85, NativeOfflineReaderPreferences.readFontScalePercent(UserSettings(mapOf(
            NativeOfflineReaderPreferences.KEY_FONT_SCALE_PERCENT to 40,
        ))))
        assertEquals(150, NativeOfflineReaderPreferences.readFontScalePercent(UserSettings(mapOf(
            NativeOfflineReaderPreferences.KEY_FONT_SCALE_PERCENT to 200,
        ))))
        assertEquals(127, NativeOfflineReaderPreferences.readFontScalePercent(UserSettings(mapOf(
            NativeOfflineReaderPreferences.KEY_FONT_SCALE_PERCENT to 127,
        ))))
    }

    @Test
    fun writingSkipsNoOpUpdatesAndPersistsValidRange() {
        var commits = 0
        val store = TestPreferences(
            mutableMapOf<String, Any>(),
            readMethods = setOf("getInt", "contains"),
            editorMethods = setOf("putInt", "commit"),
            onCommit = {
                commits++
                true
            },
        )
        assertTrue(NativeOfflineReaderPreferences.writeFontScalePercent(store.prefs, 100))
        assertEquals(0, commits)
        assertFalse(NativeOfflineReaderPreferences.KEY_FONT_SCALE_PERCENT in store.values)

        assertTrue(NativeOfflineReaderPreferences.writeFontScalePercent(store.prefs, 120))
        assertEquals(1, commits)
        assertEquals(120, NativeOfflineReaderPreferences.readFontScalePercent(store.prefs))

        assertTrue(NativeOfflineReaderPreferences.writeFontScalePercent(store.prefs, 120))
        assertEquals(1, commits)

        assertTrue(NativeOfflineReaderPreferences.writeFontScalePercent(store.prefs, 100))
        assertEquals(2, commits)
        assertEquals(100, store.values[NativeOfflineReaderPreferences.KEY_FONT_SCALE_PERCENT])

        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineReaderPreferences.writeFontScalePercent(store.prefs, 84)
        }
        assertThrows(IllegalArgumentException::class.java) {
            NativeOfflineReaderPreferences.writeFontScalePercent(store.prefs, 151)
        }
    }

    @Test
    fun readerFontScaleParticipatesInSettingsBackupAndRestore() {
        val key = NativeOfflineReaderPreferences.KEY_FONT_SCALE_PERCENT
        val portable = BackupPreferences.collect(UserSettings(mapOf(key to 125)))
        assertEquals(125, portable[key])

        val decoded = SettingsBackupDocument.decode(SettingsBackupDocument(portable, null).encode())
        val store = TestPreferences(
            mutableMapOf<String, Any>(key to 100),
            readMethods = setOf("getAll", "getInt"),
            editorMethods = setOf("putBoolean", "putInt", "putString", "remove", "commit"),
        )
        val (replacement, rollback) = BackupPreferences.prepareReplace(store.prefs, decoded.settings)
        assertTrue(replacement.commit())
        assertEquals(125, NativeOfflineReaderPreferences.readFontScalePercent(store.prefs))
        assertTrue(rollback.commit())
        assertEquals(100, NativeOfflineReaderPreferences.readFontScalePercent(store.prefs))
    }
}
