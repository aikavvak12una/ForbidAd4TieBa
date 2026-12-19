package com.forbidad4tieba.hook.config

import com.forbidad4tieba.hook.symbol.model.HookFeatureKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class KeywordRulesTest {
    private val controls = PostFilterPreferences.contentRules

    @Test
    fun addingAndRemovingRulesPreservesLiteralPunctuationAndModeAcrossReopening() {
        val original = " C++，Foo；foo;re:^old$\n[abc] "
        val store = TestPreferences(
            mutableMapOf(PostFilterPreferences.KEY_FILTER_POST_CONTENT_KEYWORD_LIST to original),
            readMethods = setOf("getString"), editorMethods = setOf("putString", "apply"),
        )
        assertEquals(listOf("C++", "Foo", "re:^old$", "[abc]"), controls.entries(store.prefs).map { it.text })
        assertEquals(0, store.writes)
        val regex = """\D{2,5}[，,;；]\d+"""
        assertNull(controls.add(store.prefs, regex, regex = true))
        assertNull(controls.add(store.prefs, "[abc]", regex = true))
        assertEquals(original, store.values[PostFilterPreferences.KEY_FILTER_POST_CONTENT_KEYWORD_LIST])
        assertEquals(KeywordRuleError.DUPLICATE, controls.add(store.prefs, regex, regex = true))
        assertEquals(KeywordRuleError.DUPLICATE, controls.add(store.prefs, "FOO", regex = false))
        assertEquals(2, store.writes)
        val literal = "新词,foo；新词\n另一个"
        assertNull(controls.add(store.prefs, literal, regex = false))
        val reopened = controls.entries(store.prefs)
        assertEquals(7, reopened.size)
        assertTrue(KeywordEntry(literal, false) in reopened)
        assertTrue(KeywordEntry(regex, true) in reopened)
        controls.remove(store.prefs, KeywordEntry("[abc]", true))
        val current = controls.read(UserSettings(store.values))
        assertNull(current.firstHit("abc"))
        assertNotNull(current.firstHit("[ABC]"))
        assertNotNull(current.firstHit("广告；42"))
        assertNull(current.firstHit("12；42"))
        assertEquals("c++", current.firstHit("C++"))
        assertNull(current.firstHit("old"))
        assertNull(current.firstHit("新词"))
        assertNull(current.firstHit("另一个"))
        controls.remove(store.prefs, KeywordEntry("[abc]", false))
        assertNull(controls.read(UserSettings(store.values)).firstHit("[abc]"))
        assertEquals(5, store.writes)
    }

    @Test
    fun oneClickStoresOneRuleIncludingPunctuationAndLineBreaks() {
        val store = TestPreferences(
            mutableMapOf(PostFilterPreferences.KEY_FILTER_POST_CONTENT_REGEX_LIST to "^old$\n^other$"),
            readMethods = setOf("getString"), editorMethods = setOf("putString", "apply"),
        )
        val literal = "A,B；C，D;E\nF"
        val regex = "^item[0-9]{2,4}\nend$"
        assertNull(controls.add(store.prefs, literal, false))
        assertNull(controls.add(store.prefs, regex, true))
        assertEquals(KeywordRuleError.DUPLICATE, controls.add(store.prefs, literal.lowercase(), false))
        assertEquals(listOf(literal, "^old$", "^other$", regex), controls.entries(store.prefs).map { it.text })
        val rules = controls.read(UserSettings(store.values))
        assertEquals(literal.lowercase(), rules.firstHit(literal))
        assertNotNull(rules.firstHit("item123\nend"))
        assertNull(rules.firstHit("A,B"))
        assertNull(rules.firstHit("item123"))
        assertNull(rules.firstHit("end"))
        controls.remove(store.prefs, KeywordEntry(literal, false))
        controls.remove(store.prefs, KeywordEntry(regex, true))
        assertEquals(listOf("^old$", "^other$"), controls.entries(store.prefs).map { it.text })
    }

    @Test
    fun invalidRuleIsNeverSavedAndBadStoredExpressionsAreIsolated() {
        val saved = mutableMapOf<String, String>()
        val store = TestPreferences(saved, readMethods = setOf("getString"))
        assertEquals(KeywordRuleError.EMPTY, controls.add(store.prefs, " \n ", false))
        assertEquals(KeywordRuleError.SYNTAX, controls.add(store.prefs, "valid\n\n[", true))
        assertEquals(KeywordRuleError.EMPTY_MATCH, controls.add(store.prefs, "a*", true))
        assertEquals(KeywordRuleError.COMPLEXITY, controls.add(store.prefs, "((ab){100}){100}", true))
        assertEquals(KeywordRuleError.COMPLEXITY, controls.add(store.prefs, "a".repeat(KeywordRegex.MAX_LENGTH + 1), true))
        val full = (0 until KeywordRegex.MAX_COUNT).joinToString("\n") { "rule$it" }
        saved[PostFilterPreferences.KEY_FILTER_POST_CONTENT_REGEX_LIST] = full
        assertEquals(KeywordRuleError.LIMIT, controls.add(store.prefs, "one more", true))
        assertEquals(0, store.writes)

        val compiled = KeywordRules.parse("C++", "[\n.*\n^ad[0-9]+$\n(?!foo)bar\n\\b")
        assertNotNull(compiled.firstHit("c++"))
        assertNotNull(compiled.firstHit("AD42"))
        assertNull(compiled.firstHit("ordinary text"))
        assertFalse(KeywordRules.parse("", "[\n.*").active)
    }

    @Test
    fun hexCodePointsAreNotCountedAsRepetitions() {
        val rules = KeywordRules.parse("", """^BILI(bili)(\x{5427})?$""")
        assertNotNull(rules.firstHit("bilibili吧"))
        assertNotNull(rules.firstHit("bilibili"))
        assertNull(rules.firstHit("bilibili吧吧"))
        assertEquals(KeywordRuleError.COMPLEXITY, KeywordRegex.compile("""(\x{5427}{100}){100}""").error)
    }

    @Test
    fun combinedSearchPreservesRuleLocalFlagsAnchorsAndNonEmptyAlternatives() {
        val expressions = listOf("(?-i)^Foo$", "^bar$", "\\bspam\\b", "^ab(c|d)$", "^开头", "结尾$", "\\d{2,4}", "x.y",
            "(?P<word>abcde)", "\\Qquoted(", "^保留空格 $")
        val combined = KeywordRules.parse("", expressions.joinToString("\n"))
        val individual = expressions.map { KeywordRules.parse("", it) }
        for (text in listOf("Foo", "foo", "BAR", "abD", "开头内容", "内容结尾", "数字12", "x_y", "abcde",
            "quoted(", "保留空格 ", "保留空格", "中间开头", "结尾中间", "unrelated")) {
            assertEquals(text, individual.any { it.firstHit(text) != null }, combined.firstHit(text) != null)
        }
        assertNotNull(combined.firstHit("BAR"))
        assertNull(combined.firstHit("foo"))
        assertNotNull(combined.firstHit("spam!"))
        assertNull(combined.firstHit("spammy"))
    }

    @Test
    fun zeroWidthBranchesAtWordBoundariesCannotMaskOtherRulesOrTriggerRepeatedScans() {
        assertEquals(KeywordRuleError.EMPTY_MATCH, KeywordRegex.compile("\\b|.*xyz").error)
        assertEquals(KeywordRuleError.EMPTY_MATCH, KeywordRegex.compile("^\\b|foo").error)
        val rules = KeywordRules.parse("", "\\b|.*xyz\n\\bspam\\b\n\\\\b")
        assertNull(rules.firstHit("a ".repeat(16000)))
        assertNotNull(rules.firstHit("a spam!"))
        assertNotNull(rules.firstHit("\\b"))
    }

    @Test
    fun regexOnlyListsRespectSwitchesCapabilitiesAndPublishedSnapshotReuse() {
        val values = mapOf(
            PostFilterPreferences.KEY_ENABLE_CUSTOM_POST_FILTER to true,
            PostFilterPreferences.KEY_FILTER_POST_FORUM_KEYWORD to true,
            PostFilterPreferences.KEY_FILTER_POST_FORUM_REGEX_LIST to "^吧名$",
            PostFilterPreferences.KEY_FILTER_POST_CONTENT_KEYWORD to true,
            PostFilterPreferences.KEY_FILTER_POST_CONTENT_REGEX_LIST to "^标题$",
            CommentFilterPreferences.KEY_ENABLE to true,
            CommentFilterPreferences.KEY_CONTENT_KEYWORD_ENABLE to true,
            CommentFilterPreferences.KEY_CONTENT_REGEX_LIST to "^评论$",
        )
        val available = HostCapabilities(mapOf(
            HookFeatureKey.ENABLE_CUSTOM_POST_FILTER to ConfigManager.ScanFeatureAvailabilityState.AVAILABLE,
            HookFeatureKey.COMMENT_LEVEL_FILTER to ConfigManager.ScanFeatureAvailabilityState.AVAILABLE,
        ))
        fun derive(overrides: Map<String, Any> = emptyMap(), host: HostCapabilities = available,
                   previous: SettingsSnapshot? = null) = EffectiveSettingsPolicy.derive(
            UserSettings(values + overrides), host, RemoteSettingsPolicy(false), previous,
        ).snapshot

        val first = derive()
        val posts = checkNotNull(first.customPostRules)
        assertNotNull(posts.forumKeywords.firstHit("吧名"))
        assertNotNull(posts.forForum!!.contentKeywords.firstHit("标题"))
        assertNotNull(first.commentLevelFilter.contentKeywords.firstHit("评论"))
        assertFalse(posts.forForum!!.forumKeyword)
        val next = derive(mapOf(PostFilterPreferences.KEY_FILTER_POST_CONTENT_REGEX_LIST to "^换词$"), previous = first)
        assertSame(first.postForumKeywordList, next.postForumKeywordList)
        assertSame(first.commentLevelFilter.contentKeywords, next.commentLevelFilter.contentKeywords)
        assertNull(next.postContentKeywordList.firstHit("标题"))
        assertNotNull(first.postContentKeywordList.firstHit("标题"))
        assertNotNull(next.postContentKeywordList.firstHit("换词"))
        for (disabled in listOf(
            derive(host = HostCapabilities(emptyMap()), previous = first),
            derive(mapOf(PostFilterPreferences.KEY_ENABLE_CUSTOM_POST_FILTER to false,
                CommentFilterPreferences.KEY_ENABLE to false), previous = first),
            derive(mapOf(PostFilterPreferences.KEY_FILTER_POST_CONTENT_KEYWORD to false,
                PostFilterPreferences.KEY_FILTER_POST_FORUM_KEYWORD to false,
                CommentFilterPreferences.KEY_CONTENT_KEYWORD_ENABLE to false), previous = first),
        )) {
            assertNull(disabled.customPostRules)
            assertFalse(disabled.commentLevelFilter.contentKeywords.active)
        }
        val backup = BackupPreferences.collect(UserSettings(values))
        assertEquals("^吧名$", backup[PostFilterPreferences.KEY_FILTER_POST_FORUM_REGEX_LIST])
        assertEquals("^标题$", backup[PostFilterPreferences.KEY_FILTER_POST_CONTENT_REGEX_LIST])
        assertEquals("^评论$", backup[CommentFilterPreferences.KEY_CONTENT_REGEX_LIST])
    }

    @Test
    fun nestedQuantifiersProcessLongNonMatchesWithoutLosingTheEndOfTheText() {
        val rules = KeywordRules.parse("", "^(a+)+b$\n推广$")
        val prefix = "a".repeat(64000)
        assertNull(rules.firstHit(prefix))
        assertNotNull(rules.firstHit(prefix + "b"))
        assertNotNull(rules.firstHit(prefix + "推广"))
    }
}
