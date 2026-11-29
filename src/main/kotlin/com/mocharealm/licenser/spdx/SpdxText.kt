package com.mocharealm.licenser.spdx

import java.util.Locale

/** Matching only: never use normalized text for legal distribution. */
internal object SpdxText {
    private val space = Regex("(?U)\\s+")
    private val dash = Regex("[\\p{Pd}\\u2212]")
    private val quote = Regex("[\\u2018\\u2019\\u201A\\u201B\\u201C\\u201D\\u201E\\u201F\\u00AB\\u00BB'\"]")
    private val doubleQuotePair = Regex("``|''|[\\u2018\\u2019]{2}")
    private val protocol = Regex("(?i)https?://")
    private val copyrightPair = Regex("(?iu)\\bcopyright[ \\t]*(?:\\(c\\)|©)")
    private val copyright = Regex("(?iu)\\(c\\)|©")
    private val separator = Regex("(?m)^[ \\t]*([^\\p{L}\\p{N}\\s])\\1{2,}[ \\t]*$")
    private val heading = Regex("(?m)^[ \\t]*#{1,6}[ \\t]+(?=\\S)")
    private val starPrefix = Regex("^\\*(?:[ \\t]|$)")
    private val words: Map<String, String> = run {
        val groups = sortedMapOf<String, Set<String>>()
        SpdxText::class.java.getResourceAsStream("/com/mocharealm/licenser/equivalentwords.txt")?.bufferedReader()?.useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith('#') }.forEach { line ->
                val merged = sortedSetOf<String>()
                line.split(',').map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.forEach {
                    merged.add(it)
                    merged.addAll(groups[it].orEmpty())
                }
                merged.forEach { groups[it] = merged }
            }
        }
        groups.mapValues { it.value.first() }
    }
    private val equivalents = if (words.isEmpty()) Regex("(?!)") else Regex(
        "(?iu)(?<![\\p{L}\\p{N}_])(?:" + words.keys.sortedWith(compareByDescending<String> { it.length }.thenBy { it }).joinToString("|", transform = Regex::escape) + ")(?![\\p{L}\\p{N}_])"
    )
    fun whitespace(s: String) = space.replace(s, " ").trim()
    fun fragment(s: String): String {
        val text = space.replace(copyright.replace(copyrightPair.replace(protocol.replace(quote.replace(doubleQuotePair.replace(dash.replace(heading.replace(s, ""), "-"), "\"").replace('`', '"'), "\""), "http://"), "copyright"), "copyright"), " ")
        return equivalents.replace(text.replace("\uFEFF", "")) { words.getValue(it.value.lowercase(Locale.ROOT)) }
    }
    fun normalized(s: String) = fragment(s).trim()
    fun variants(raw: String): List<String> = buildSet {
        add(normalized(raw))
        val unframed = stripStarFrames(raw)
        val cleaned = separator.replace(unframed, "")
        add(normalized(cleaned))
        val block = cleaned.trim()
        if (block.startsWith("/*") && block.endsWith("*/")) {
            add(normalized(block.substring(2, block.length - 2).replace(Regex("(?m)^[ \\t]*\\*(?:[ \\t]|$)"), "")))
        }
        val lines = cleaned.split(Regex("\\R"))
        val nonempty = lines.filter { it.isNotBlank() }
        if (nonempty.size >= 2 && nonempty.all { starPrefix.containsMatchIn(it.trimStart()) }) {
            add(normalized(lines.joinToString("\n") { starPrefix.replaceFirst(it.trimStart(), "") }))
        }
        for (prefix in listOf("//", "#", "--", ";")) {
            if (nonempty.size >= 2 && nonempty.all { it.trimStart().startsWith(prefix) }) {
                add(normalized(lines.joinToString("\n") { if (it.isBlank()) "" else it.trimStart().removePrefix(prefix) }))
            }
        }
    }.toList()

    private fun stripStarFrames(raw: String): String {
        val lines = raw.lines()
        val result = mutableListOf<String>()
        var index = 0
        while (index < lines.size) {
            val fence = lines[index].trim()
            if (fence.length >= 3 && fence.all { it == '*' }) {
                var end = index + 1
                while (end < lines.size) {
                    val line = lines[end].trim()
                    if (line.length < 2 || line.all { it == '*' } || line.first() != '*' || line.last() != '*') break
                    end++
                }
                if (end > index + 1 && lines.getOrNull(end)?.trim() == fence) {
                    for (inside in index + 1 until end) {
                        result.add(lines[inside].trim().trim('*'))
                    }
                    index = end + 1
                    continue
                }
            }
            result.add(lines[index++])
        }
        return result.joinToString("\n")
    }
}
