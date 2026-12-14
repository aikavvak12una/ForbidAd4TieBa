package com.forbidad4tieba.hook.config

import android.content.SharedPreferences
import com.google.re2j.Pattern
import org.json.JSONArray
import org.json.JSONException

internal enum class KeywordRuleError { EMPTY, DUPLICATE, SYNTAX, EMPTY_MATCH, COMPLEXITY, LIMIT }

internal data class KeywordEntry(val text: String, val regex: Boolean)

internal class KeywordRulePreferences(
    private val keywords: StringPreference,
    private val expressions: StringPreference,
) {
    fun read(values: SettingsValues, previous: KeywordRules? = null): KeywordRules =
        KeywordRules.parse(keywords.read(values).orEmpty(), expressions.read(values).orEmpty(), previous)

    fun entries(prefs: SharedPreferences): List<KeywordEntry> = buildList {
        parseKeywords(keywords.read(prefs).orEmpty()).forEach { add(KeywordEntry(it, false)) }
        parseExpressions(expressions.read(prefs).orEmpty()).forEach { add(KeywordEntry(it, true)) }
    }

    fun add(prefs: SharedPreferences, input: String, regex: Boolean): KeywordRuleError? {
        if (input.isBlank()) return KeywordRuleError.EMPTY
        val preference = if (regex) expressions else keywords
        val stored = preference.read(prefs).orEmpty()
        val current = if (regex) parseExpressions(stored).toList() else parseKeywords(stored)
        val rule = if (regex) input else input.trim()
        if (current.any { it.equals(rule, ignoreCase = !regex) }) return KeywordRuleError.DUPLICATE
        if (regex) {
            if (current.size >= KeywordRegex.MAX_COUNT) return KeywordRuleError.LIMIT
            KeywordRegex.compile(rule).error?.let { return it }
        }
        prefs.edit().putString(preference.key, encodeRules(current + rule)).apply()
        return null
    }

    fun remove(prefs: SharedPreferences, entry: KeywordEntry) {
        val preference = if (entry.regex) expressions else keywords
        val stored = preference.read(prefs).orEmpty()
        val current = if (entry.regex) parseExpressions(stored).toList() else parseKeywords(stored)
        if (entry.text in current) {
            prefs.edit().putString(preference.key, encodeRules(current - entry.text)).apply()
        }
    }
}

private const val RULES_PREFIX = "FA4TB:rules:1:"

private fun encodeRules(rules: List<String>): String =
    if (rules.isEmpty()) "" else RULES_PREFIX + JSONArray(rules).toString()

private fun decodeRules(raw: String): Sequence<String>? {
    if (!raw.startsWith(RULES_PREFIX)) return null
    val array = try {
        JSONArray(raw.substring(RULES_PREFIX.length))
    } catch (_: JSONException) {
        return emptySequence()
    }
    return (0 until array.length()).asSequence().mapNotNull { array.opt(it) as? String }
}

private fun parseKeywords(raw: String): List<String> =
    (decodeRules(raw) ?: raw.splitToSequence('\n', ',', '，', ';', '；').map { it.trim() })
        .filterNot { it.isBlank() }.distinctBy { it.lowercase() }.toList()

private fun parseExpressions(raw: String): Sequence<String> =
    (decodeRules(raw) ?: raw.lineSequence()).filterNot { it.isBlank() }.distinct()

internal object KeywordRegex {
    const val MAX_COUNT = 32
    const val MAX_LENGTH = 256
    private const val BATCH_SIZE = 8
    private const val MAX_PROGRAM_SIZE = 256
    private const val MAX_EXPANSION = 32768
    private val escapeOrRepeat = Regex("""\\(?:x\{[0-9a-fA-F]+\}|.)|\{([0-9]{1,8})(?:,([0-9]{0,8}))?\}""")

    class Result(val pattern: Pattern? = null, val error: KeywordRuleError? = null)

    fun compile(source: String): Result {
        if (source.length > MAX_LENGTH || exceedsExpansionBudget(source)) {
            return Result(error = KeywordRuleError.COMPLEXITY)
        }
        return compilePattern(source)
    }

    fun prepare(raw: String): Array<Pattern> {
        val compiled = parseExpressions(raw).take(MAX_COUNT).mapNotNull { compile(it).pattern }.toList()
        if (compiled.size < 2) return compiled.toTypedArray()
        return compiled.chunked(BATCH_SIZE).flatMap { batch ->
            if (batch.size == 1 || batch.sumOf { it.programSize() } > MAX_PROGRAM_SIZE ||
                batch.any { it.pattern().contains("\\Q") || it.namedGroups().isNotEmpty() }
            ) return@flatMap batch
            val combined = batch.joinToString("|") { "(?:${it.pattern()})" }
            compilePattern(combined).pattern?.let { listOf(it) } ?: batch
        }.toTypedArray()
    }

    private fun compilePattern(source: String): Result {
        return try {
            val pattern = Pattern.compile(source, Pattern.CASE_INSENSITIVE)
            when {
                pattern.programSize() > MAX_PROGRAM_SIZE -> Result(error = KeywordRuleError.COMPLEXITY)
                matchesWithoutConsumingText(pattern) -> Result(error = KeywordRuleError.EMPTY_MATCH)
                else -> Result(pattern)
            }
        } catch (_: RuntimeException) {
            Result(error = KeywordRuleError.SYNTAX)
        } catch (_: StackOverflowError) {
            Result(error = KeywordRuleError.COMPLEXITY)
        }
    }

    private fun matchesWithoutConsumingText(pattern: Pattern): Boolean {
        if (pattern.matcher("").find()) return true
        val source = pattern.pattern()
        if ("\\b" !in source) return false
        val atWordBoundary = source.replace("\\b", "\\B")
        return Pattern.compile(atWordBoundary, Pattern.CASE_INSENSITIVE).matcher("").find()
    }

    private fun exceedsExpansionBudget(source: String): Boolean {
        if ('{' !in source) return false
        var budget = MAX_EXPANSION / source.length
        for (match in escapeOrRepeat.findAll(source)) {
            val minimum = match.groups[1]?.value ?: continue
            val copies = (match.groupValues[2].toIntOrNull() ?: minimum.toInt()).coerceAtLeast(1)
            if (copies > budget) return true
            budget /= copies
        }
        return false
    }
}

class KeywordRules private constructor(
    private val keywordText: String,
    private val regexText: String,
    internal val literals: List<String>,
    private val patterns: Array<Pattern>,
) {
    internal val active = literals.isNotEmpty() || patterns.isNotEmpty()
    private val needsCaseFolding = BooleanArray(literals.size) { index ->
        literals[index].any { it !in '\u4e00'..'\u9fff' && it !in '0'..'9' }
    }
    private val foldForumName = needsCaseFolding.any { it }

    internal fun firstHit(text: String, forumName: Boolean = false): String? {
        if (literals.isNotEmpty()) {
            val value = if (forumName && foldForumName) text.lowercase() else text
            for (index in literals.indices) {
                val keyword = literals[index]
                if (value.contains(keyword, ignoreCase = !forumName && needsCaseFolding[index])) return keyword
            }
        }
        for (pattern in patterns) {
            val matcher = pattern.matcher(text)
            if (matcher.find() && matcher.end() > matcher.start()) return "regex"
        }
        return null
    }

    override fun toString(): String = if (patterns.isEmpty()) literals.toString()
        else "KeywordRules(literals=${literals.size}, patterns=${patterns.size})"

    companion object {
        internal val EMPTY = KeywordRules("", "", emptyList(), emptyArray())

        internal fun parse(keywords: String, expressions: String = "", previous: KeywordRules? = null): KeywordRules {
            if (keywords.isEmpty() && expressions.isEmpty()) return EMPTY
            if (previous?.keywordText == keywords && previous.regexText == expressions) return previous
            val literals = if (previous?.keywordText == keywords) previous.literals
                else parseKeywords(keywords).map { it.lowercase() }
            val patterns = when {
                previous?.regexText == expressions -> previous.patterns
                expressions.isEmpty() -> emptyArray()
                else -> KeywordRegex.prepare(expressions)
            }
            return KeywordRules(keywords, expressions, literals, patterns)
        }
    }
}
