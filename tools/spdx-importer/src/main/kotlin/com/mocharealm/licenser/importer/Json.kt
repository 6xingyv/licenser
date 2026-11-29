package com.mocharealm.licenser.importer

/** Small strict JSON reader for the offline SPDX importer only. */
internal class Json private constructor(private val source: String) {
    private var pos = 0
    private fun space() { while (pos < source.length && source[pos] in " \t\r\n") pos++ }
    private fun eat(c: Char): Boolean { space(); if (source.getOrNull(pos) != c) return false; pos++; return true }
    private fun expect(c: Char) { require(eat(c)) { "Expected $c at $pos" } }
    private fun string(): String {
        expect('"')
        return buildString {
            while (true) {
                val c = source.getOrNull(pos++) ?: throw IllegalArgumentException("Unclosed JSON string")
                if (c == '"') break
                if (c != '\\') { require(c.code >= 32); append(c); continue }
                when (val e = source.getOrNull(pos++)) {
                    '"', '\\', '/' -> append(e)
                    'b' -> append('\b'); 'f' -> append('\u000c'); 'n' -> append('\n'); 'r' -> append('\r'); 't' -> append('\t')
                    'u' -> { require(pos + 4 <= source.length); append(source.substring(pos, pos + 4).toInt(16).toChar()); pos += 4 }
                    else -> throw IllegalArgumentException("Invalid escape at $pos")
                }
            }
        }
    }
    private fun value(depth: Int = 0): Any? {
        require(depth <= 64) { "JSON nesting too deep" }; space()
        return when (source.getOrNull(pos)) {
            '"' -> string()
            '{' -> { pos++; val map = linkedMapOf<String, Any?>(); if (!eat('}')) { do { val k = string(); expect(':'); require(k !in map) { "Duplicate key $k" }; map[k] = value(depth + 1) } while (eat(',')); expect('}') }; map }
            '[' -> { pos++; val list = mutableListOf<Any?>(); if (!eat(']')) { do { list.add(value(depth + 1)) } while (eat(',')); expect(']') }; list }
            't' -> keyword("true", true); 'f' -> keyword("false", false); 'n' -> keyword("null", null)
            else -> { val m = number.find(source, pos); require(m != null && m.range.first == pos) { "Invalid JSON at $pos" }; pos = m.range.last + 1; m.value.toBigDecimal() }
        }
    }
    private fun keyword(word: String, value: Any?): Any? { require(source.startsWith(word, pos)); pos += word.length; return value }
    companion object {
        private val number = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
        fun parse(source: String): Map<String, Any?> {
            val p = Json(source); val value = p.value(); p.space(); require(p.pos == source.length)
            @Suppress("UNCHECKED_CAST") return value as? Map<String, Any?> ?: error("Expected JSON object")
        }
    }
}
