package com.mocharealm.licenser.spdx

import java.util.Locale
import java.util.regex.Pattern

/** Full-document SPDX matcher. Strict and equivalent matching share the parsed rules. */
internal class SpdxTemplate private constructor(
    private val pattern: Pattern,
    private val names: List<String>,
    private val anchor: String,
    private val equivalent: Boolean,
    private val relaxed: SpdxTemplate? = null,
    private val publishedForms: Map<String, String> = emptyMap(),
    private val originalForPublishedForms: String? = null,
) {
    data class Capture(val occurrence: Int, val name: String, val value: String)
    data class Match(val captures: List<Capture>) {
        val variables: Map<String, List<String>> get() = captures.groupBy({ it.name }, { it.value })
    }
    private sealed interface Rule {
        data class Fixed(val text: String) : Rule
        data class Variable(val name: String, val original: String, val regex: String) : Rule
        data object OptionalStart : Rule
        data object OptionalEnd : Rule
    }
    fun hasAttributionVariables() = names.any(::attributionName)
    fun hasNonAttributionVariables() = names.any {
        !attributionName(it) && !bulletName.matches(it) && it != "__xml_example_copyright"
    }
    fun match(text: String): Match? = if (text.length > MAX_INPUT) null else matchPrepared(SpdxText.whitespace(text), SpdxText.variants(text))
    fun matchPrepared(normalized: String, variants: List<String>): Match? =
        matchRules(normalized, variants) ?: if (normalized in publishedForms.values) Match(emptyList()) else null

    // A published form must still have an independently working XML matcher.
    fun matchesOriginalRules(): Boolean = originalForPublishedForms?.let {
        matchRules(it, SpdxText.variants(it)) != null
    } ?: true

    fun publishedFormsMatchSources(reference: String, fixture: String): Boolean {
        return publishedForms.all { (origin, form) ->
            val source = if (origin == "publisher") reference else fixture
            form == SpdxText.whitespace(source)
        }
    }

    private fun matchRules(normalized: String, variants: List<String>): Match? =
        matchNormalized(normalized) ?: relaxed?.let { matcher -> variants.firstNotNullOfOrNull(matcher::matchNormalized) }
    fun matchNormalized(normalized: String): Match? {
        if (normalized.length > MAX_INPUT || !(if (equivalent) normalized.lowercase(Locale.ROOT) else normalized).contains(anchor)) return null
        return try {
            val matcher = pattern.matcher(BudgetSequence(normalized, Budget()))
            if (!matcher.matches()) null else Match(names.mapIndexedNotNull { i, name ->
                matcher.group("v$i")?.let { Capture(i, name, it) }
            })
        } catch (_: BudgetExceeded) { null } catch (_: StackOverflowError) { null }
    }
    private class Budget { var remaining = 2_000_000; fun tick() { if (--remaining < 0) throw BudgetExceeded() } }
    private class BudgetExceeded : RuntimeException(null, null, false, false)
    private class BudgetSequence(private val text: String, private val budget: Budget) : CharSequence {
        override val length get() = text.length
        override fun get(index: Int): Char { budget.tick(); return text[index] }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = BudgetSequence(text.substring(startIndex, endIndex), budget)
        override fun toString() = text
    }
    companion object {
        private const val MAX_INPUT = 256 * 1024
        // SPDX serializes padding at markup boundaries, even inside quotes and before punctuation.
        // Never make spaces between ordinary words optional.
        private const val EDGE_WS = "(?: |(?<= )|(?=\\A|\\z)|(?<=[\"'`(<\\[/])|(?=[\"'`),.;:!?%>\\]/]))"
        private val space = Regex("(?U)\\s+")
        private val bulletName = Regex("__xml_bullet_[0-9]+")
        private fun attributionName(name: String) = name.matches(Regex("(?i)copyright(?:Notice)?[0-9]*"))
        fun compile(source: String, forms: List<SpdxPublishedForms.Form> = emptyList()): SpdxTemplate {
            val rules = parse(source)
            val original = if (forms.isEmpty()) null else SpdxText.whitespace(originalText(rules))
            val published = original?.let { text -> forms.associate { it.origin to it.render(text) } }.orEmpty()
            return compile(rules, false, compile(rules, true), published, original)
        }
        private fun originalText(rules: List<Rule>): String = buildString {
            for (rule in rules) when (rule) {
                is Rule.Fixed -> append(rule.text)
                is Rule.Variable -> append(rule.original)
                Rule.OptionalStart, Rule.OptionalEnd -> Unit
            }
        }
        private fun parse(source: String): List<Rule> = buildList {
            require(source.isNotBlank() && source.length <= MAX_INPUT) { "Empty or oversized SPDX template" }
            var cursor = 0
            var depth = 0
            var count = 0
            while (cursor < source.length) {
                var start = source.indexOf("<<", cursor)
                // A literal '<' immediately followed by a template marker produces
                // '<<<endOptional>>' (not an unknown '<endOptional' rule).
                while (start >= 0 && source.startsWith("<<<", start)) start++
                add(Rule.Fixed(source.substring(cursor, if (start < 0) source.length else start)))
                if (start < 0) break
                require(++count <= 512) { "Too many SPDX template rules" }
                val end = delimiter(source, start + 2, ">>")
                require(end >= 0) { "Unclosed template rule" }
                val fields = fields(source.substring(start + 2, end))
                val attributes = linkedMapOf<String, String>()
                fields.drop(1).forEach { field ->
                    val eq = field.indexOf('=')
                    require(eq > 0) { "Invalid template attribute: $field" }
                    val key = field.substring(0, eq).trim()
                    require(attributes.put(key, value(field.substring(eq + 1))) == null) { "Duplicate attribute: $key" }
                }
                when (fields.first().trim()) {
                    "beginOptional" -> { require(attributes.keys.all { it == "name" } && ++depth <= 32); add(Rule.OptionalStart) }
                    "endOptional" -> { require(depth-- > 0 && attributes.isEmpty()); add(Rule.OptionalEnd) }
                    "var" -> {
                        require(attributes.keys == setOf("name", "original", "match"))
                        val name = attributes.getValue("name")
                        val regex = attributes.getValue("match")
                        require(name.isNotBlank()) { "Missing variable name" }
                        require(!Regex("\\\\(?:[1-9]|k)|\\(\\?<[^=!]|\\[\\[:").containsMatchIn(regex)) { "Unsupported SPDX regex construct" }
                        Pattern.compile(regex)
                        add(Rule.Variable(name, attributes.getValue("original"), regex))
                    }
                    else -> errorRule(fields.first())
                }
                cursor = end + 2
            }
            require(depth == 0) { "Unclosed optional" }
        }
        private fun errorRule(type: String): Nothing = throw IllegalArgumentException("Unsupported template rule: $type")
        private fun compile(
            rules: List<Rule>,
            equivalent: Boolean,
            relaxed: SpdxTemplate? = null,
            publishedForms: Map<String, String> = emptyMap(),
            originalForPublishedForms: String? = null,
        ): SpdxTemplate {
            val names = mutableListOf<String>()
            var depth = 0
            var anchor = ""
            val regex = buildString {
                append("\\A")
                for (rule in rules) when (rule) {
                    is Rule.Fixed -> {
                        val fixed = if (equivalent) SpdxText.fragment(rule.text) else rule.text
                        // Internal whitespace is already normalized. Quote entire literal runs,
                        // rather than creating one backtracking group per word.
                        val literal = SpdxText.whitespace(fixed)
                        val edge = EDGE_WS
                        if (literal.isEmpty()) {
                            if (fixed.isNotEmpty()) append(edge)
                        } else {
                            if (space.containsMatchIn(fixed.take(1))) append(edge)
                            append(Pattern.quote(literal))
                            if (space.containsMatchIn(fixed.takeLast(1))) append(edge)
                        }
                        val key = if (equivalent) literal.lowercase(Locale.ROOT) else literal
                        if (depth == 0 && key.length > anchor.length) anchor = key
                    }
                    Rule.OptionalStart -> { depth++; append("(?:") }
                    Rule.OptionalEnd -> { depth--; append(")?") }
                    is Rule.Variable -> {
                        val original = if (equivalent) SpdxText.normalized(rule.original) else SpdxText.whitespace(rule.original)
                        append("(?<v${names.size}>(?:")
                        if (original.isNotEmpty()) append(Pattern.quote(original)).append('|')
                        // For an unconstrained alternative, try the nearest following
                        // clause before scanning the rest of the document.
                        append(if (rule.regex == ".+" || rule.regex == ".*") rule.regex + "?" else rule.regex)
                        append("))")
                        names.add(rule.name)
                    }
                }
                append("\\z")
            }
            require(anchor.isNotEmpty()) { "Template has no mandatory fixed text" }
            val flags = Pattern.UNICODE_CHARACTER_CLASS or if (equivalent) Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE else 0
            return SpdxTemplate(Pattern.compile(regex, flags), names.toList(), anchor, equivalent, relaxed,
                publishedForms, originalForPublishedForms)
        }
        private fun delimiter(text: String, from: Int, token: String): Int {
            var i = from; var quoted = false
            while (i < text.length) {
                when (text[i]) {
                    '\\' -> { i += 2; continue }
                    '"' -> quoted = !quoted
                    else -> if (!quoted && text.startsWith(token, i)) return i
                }
                i++
            }
            require(!quoted) { "Unclosed quoted attribute" }
            return -1
        }
        private fun fields(rule: String): List<String> = buildList {
            var start = 0
            while (true) {
                val end = delimiter(rule, start, ";")
                if (end < 0) { add(rule.substring(start)); break }
                add(rule.substring(start, end)); start = end + 1
            }
        }
        private fun value(raw: String): String {
            val s = raw.trim()
            val unquoted = if (s.startsWith('"')) { require(s.length >= 2 && s.endsWith('"')); s.substring(1, s.length - 1) } else s
            return unquoted.replace("\\;", ";").replace("\\\"", "\"")
        }
    }
}
