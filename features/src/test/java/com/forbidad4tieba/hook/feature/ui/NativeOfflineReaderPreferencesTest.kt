package com.forbidad4tieba.hook.feature.ui

import com.forbidad4tieba.hook.ui.TiebaAccountIdentity
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeOfflineReaderPreferencesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun accountDigestIsUnsaltedSha256OfTheNumericUid() {
        assertEquals("5994471abb01112afcc18159f6cc74b4f511b99806da59b3caf5a9c173cacfc5",
            TiebaAccountIdentity.accountIdSha256("12345"))
        assertTrue(TiebaAccountIdentity.accountIdSha256("12346") != TiebaAccountIdentity.accountIdSha256("12345"))
    }

    @Test
    fun readingWithoutSavedPreferencesDoesNotCreateFiles() {
        val root = File(temporary.root, "absent")
        assertEquals(100, NativeOfflineReaderPreferences.read(root, "12345") { throw AssertionError(it) })
        assertTrue(!root.exists())
    }

    @Test
    fun accountsShareOneFileAndUpdatingOnePreservesTheOther() {
        val root = temporary.newFolder()
        NativeOfflineReaderPreferences.write(root, "12345", 115)
        NativeOfflineReaderPreferences.write(root, "12346", 130)
        NativeOfflineReaderPreferences.write(root, "12345", 127)

        assertEquals(127, NativeOfflineReaderPreferences.read(root, "12345") { throw AssertionError(it) })
        assertEquals(130, NativeOfflineReaderPreferences.read(root, "12346") { throw AssertionError(it) })
        assertEquals(100, NativeOfflineReaderPreferences.read(root, "12347") { throw AssertionError(it) })
        val saved = JSONObject(File(root, "reading.json").readText())
        assertEquals(setOf(TiebaAccountIdentity.accountIdSha256("12345"), TiebaAccountIdentity.accountIdSha256("12346")),
            saved.keys().asSequence().toSet())
        assertEquals(listOf("reading.json"), root.list()!!.toList())
    }

    @Test
    fun writingTheEffectiveDefaultOrUnchangedSizeDoesNotWrite() {
        val root = File(temporary.root, "absent")
        NativeOfflineReaderPreferences.write(root, "12345", 100)
        assertFalse(root.exists())

        NativeOfflineReaderPreferences.write(root, "12345", 115)
        val file = File(root, "reading.json").toPath()
        Files.setLastModifiedTime(file, FileTime.fromMillis(123456789000L))
        val before = Files.getLastModifiedTime(file)
        NativeOfflineReaderPreferences.write(root, "12345", 115)
        NativeOfflineReaderPreferences.write(root, "12346", 100)
        assertEquals(before, Files.getLastModifiedTime(file))
        assertEquals(listOf("reading.json"), root.list()!!.toList())
    }

    @Test
    fun damagedSharedPreferencesReportReadFailureAndCannotBeOverwritten() {
        val root = temporary.newFolder()
        val file = File(root, "reading.json")
        val damaged = "{\"${TiebaAccountIdentity.accountIdSha256("12345")}\":115"
        file.writeText(damaged)
        var reported = false
        assertEquals(100, NativeOfflineReaderPreferences.read(root, "12345") { reported = true })
        assertTrue(reported)
        assertThrows(Exception::class.java) { NativeOfflineReaderPreferences.write(root, "12346", 130) }
        assertEquals(damaged, file.readText())
        assertEquals(listOf("reading.json"), root.list()!!.toList())
    }

    @Test
    fun readerIgnoresOldAccountDatabasesWithoutChangingThem() {
        val root = temporary.newFolder()
        val oldFile = File(root, "accounts/${TiebaAccountIdentity.accountIdSha256("12345")}/reading.db")
        assertTrue(oldFile.parentFile!!.mkdirs())
        oldFile.writeText("old development data")

        assertEquals(100, NativeOfflineReaderPreferences.read(root, "12345") { throw AssertionError(it) })
        NativeOfflineReaderPreferences.write(root, "12345", 115)
        assertEquals(115, NativeOfflineReaderPreferences.read(root, "12345") { throw AssertionError(it) })
        assertEquals("old development data", oldFile.readText())
    }
}
