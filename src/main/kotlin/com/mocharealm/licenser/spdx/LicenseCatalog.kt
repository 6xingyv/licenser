package com.mocharealm.licenser.spdx

import com.mocharealm.licenser.model.Model
import java.util.Locale

internal object LicenseCatalog {
    data class Entry(val id: String, val kind: String, val body: String, val normalized: String, val equivalent: String, val template: SpdxTemplate?, val templateError: String? = null) {
        fun attribution() = kind == "attribution"
        fun exception() = kind.startsWith("exception")
        fun variable() = template?.hasNonAttributionVariables() ?: kind.endsWith("variable")
    }
    private data class Candidate(val entry: Entry, val header: String, val body: String, val canonical: Boolean)
    private data class Attribution(val start: Int, val end: Int) {
        fun extract(text: String) = text.substring(start, end)
        fun without(text: String) = text.removeRange(start, end)
    }
    private val copyright = Regex("(?im)^\\s*(?:[-*]\\s*)?copyright(?:\\s|©|\\().+")
    private val headerLine = Regex("(?i)^\\s*(?:[-*]\\s*)?(?:copyright(?:\\s|©|\\().+|©\\s*.+|all rights reserved\\.?)\\s*$")
    private fun resource(path: String): String = requireNotNull(LicenseCatalog::class.java.getResourceAsStream("/com/mocharealm/licenser/$path")) { "Missing catalog resource: $path" }.bufferedReader().use { it.readText() }.replace("\r\n", "\n").replace('\r', '\n')
    private val catalog = sortedMapOf<String, Entry>().apply {
        val forms = LicenseCatalog::class.java.getResourceAsStream("/com/mocharealm/licenser/published-forms.tsv")
            ?.bufferedReader()?.use { SpdxPublishedForms.read(it.readText(), resource("spdx-version.txt").trim()) }
            .orEmpty()
        resource("catalog.tsv").lineSequence().filter { it.isNotBlank() && !it.startsWith('#') }.forEach { line ->
            val fields = line.split('\t')
            require(fields.size in 3..4) { "Invalid catalog row: $line" }
            val (id, kind, path) = fields
            val body = resource(path)
            var templateError: String? = null
            val template = fields.getOrNull(3)?.takeIf { it.isNotBlank() }?.let { source ->
                val text = resource(source)
                try { SpdxTemplate.compile(text, forms[id].orEmpty()) }
                catch (e: IllegalArgumentException) { templateError = e.message ?: e.javaClass.simpleName; null }
                catch (_: StackOverflowError) { templateError = "Regex compiler stack exhausted"; null }
            }
            require(body.isNotBlank() && put(id, Entry(id, kind, body, normalize(body), SpdxText.normalized(body).lowercase(Locale.ROOT), template, templateError)) == null) { "Invalid/duplicate entry: $id" }
        }
        require(keys.containsAll(forms.keys)) { "Published SPDX forms without catalog entries: ${forms.keys - keys}" }
    }
    fun normalize(s: String) = SpdxText.whitespace(s)
    fun entry(id: String) = catalog[id] ?: catalog[canonicalId(id)]
    fun entries(): Collection<Entry> = catalog.values
    fun matchesTemplate(entry: Entry, text: String): Boolean =
        entry.template?.let { template ->
            template.match(text) != null || matchesAfterAttribution(template, text, attribution(entry, text))
        } ?: false

    fun canonicalId(id: String): String {
        if (id.endsWith("-or-later")) return id.removeSuffix("-or-later") + "-only"
        val base = id.removeSuffix("+")
        return if (base.matches(Regex("(?:A?GPL|LGPL|GFDL)-[0-9.]+"))) "$base-only" else base
    }
    fun leaves(expressions: Collection<String>) = expressions.flatMap { expression -> Regex("[A-Za-z0-9][A-Za-z0-9.\\-:+]*").findAll(expression).map { it.value }.filterNot { it in setOf("AND", "OR", "WITH") }.toList() }.toSortedSet()
    fun ingest(m: Model.Module, text: String, infer: Boolean = true, originalKind: String = "LICENSE") {
        val normalized = normalize(text)
        val equivalents = if (text.length <= 256 * 1024) SpdxText.variants(text) else emptyList()
        val declared = leaves(m.licenses)
        var candidates = catalog.values.mapNotNull { candidate(it, text, normalized, equivalents) }
        if (candidates.size > 1) {
            val preferred = candidates.filter { it.entry.id in declared }
            val aliases = candidates.filter { c -> declared.any { canonicalId(it) == c.entry.id } }
            candidates = preferred.ifEmpty { aliases.ifEmpty { candidates } }
        }
        if (candidates.size > 1) candidates = candidates.filter { it.canonical }.ifEmpty { candidates }
        val c = candidates.singleOrNull()
        if (c == null) { m.add(originalKind, text); return }
        val e = c.entry
        if (c.header.isNotBlank()) m.add("LICENSE HEADER [${e.id}]", c.header)
        m.add(if (e.exception()) "EXCEPTION" else "LICENSE", c.body)
        m.matchedLegalHashes.add(Model.sha(c.body.replace("\r\n", "\n").replace('\r', '\n')))
        m.matchedTexts.add(e.id)
        if (infer && !e.exception() && declared.none { it == e.id || canonicalId(it) == e.id }) m.licenses.add(e.id)
    }
    private fun candidate(e: Entry, text: String, normalized: String, equivalents: List<String>): Candidate? {
        if (normalized == e.normalized) return Candidate(e, "", e.body, true)
        if (equivalents.any { it.equals(e.equivalent, ignoreCase = true) }) return Candidate(e, "", text, false)
        val header = attribution(e, text)
        val template = e.template ?: return null
        val matches = template.matchPrepared(normalized, equivalents) != null || matchesAfterAttribution(template, text, header)
        if (!matches) return null
        if (header != null) {
            val reference = attribution(e, e.body)?.without(e.body) ?: e.body
            val body = header.without(text)
            if (normalize(body) == normalize(reference)) return Candidate(e, header.extract(text), reference, true)
            return Candidate(e, header.extract(text), body, false)
        }
        return Candidate(e, "", text, false)
    }

    private fun attribution(entry: Entry, text: String): Attribution? {
        if (!entry.attribution()) return null
        val leadingEnd = headerEnd(text, 0)
        if (leadingEnd > 0) return Attribution(0, leadingEnd)

        // Some catalog entries put the SPDX title before the copyright block.
        val afterTitle = text.indexOf('\n') + 1
        val afterReferenceTitle = entry.body.indexOf('\n') + 1
        if (afterTitle == 0 || afterReferenceTitle == 0 ||
            !normalize(text.substring(0, afterTitle)).equals(normalize(entry.body.substring(0, afterReferenceTitle)), ignoreCase = true) ||
            headerEnd(entry.body, afterReferenceTitle) == 0
        ) return null
        val end = headerEnd(text, afterTitle)
        return if (end > 0) Attribution(afterTitle, end) else null
    }

    private fun matchesAfterAttribution(template: SpdxTemplate, text: String, header: Attribution?): Boolean =
        header != null && !template.hasAttributionVariables() && template.match(header.without(text)) != null

    private fun headerEnd(text: String, offset: Int): Int {
        var start = offset; var end = offset; var found = false
        while (start < text.length) {
            val newline = text.indexOf('\n', start)
            if (newline < 0) break
            val line = text.substring(start, newline).trim()
            if (line.isNotEmpty()) {
                if (!headerLine.matches(line)) break
                if (copyright.containsMatchIn(line) || line.startsWith("©")) found = true
            }
            end = newline + 1; start = end
        }
        return if (found && end < text.length) end else 0
    }
    fun complete(m: Model.Module) {
        val requested = leaves(m.licenses)
        if (requested.any { canonicalId(it) == "LGPL-3.0-only" }) requested.add("GPL-3.0-only")
        val raw = m.legal.values.any { l -> l.kind in setOf("LICENSE", "EXCEPTION") && l.hash() !in m.matchedLegalHashes && catalog.values.none { it.body == l.body } }
        for (id in requested) {
            if (id in m.matchedTexts || canonicalId(id) in m.matchedTexts) continue
            val e = entry(id)
            if (e == null) {
                if ("LicenseRef-" in id && raw && requested.size == 1) continue
                m.diagnostics.add("Missing verified legal text for $id; supply licenseFile")
                continue
            }
            m.add(if (e.exception()) "REFERENCE EXCEPTION" else "REFERENCE LICENSE", e.body)
            if (raw) m.diagnostics.add("Unverified supplied license text for $id; canonical reference included separately")
            if (e.variable()) m.diagnostics.add("Template has variable terms for $id; verify against original licenseFile")
        }
        for (id in requested) {
            val e = entry(id) ?: continue
            if (e.attribution() && m.legal.values.none { l -> l.kind == "COPYRIGHT" || (l.kind == "LICENSE HEADER [${e.id}]" || l.kind == "LICENSE" && l.hash() in m.matchedLegalHashes) && (copyright.containsMatchIn(l.body) || l.body.trimStart().startsWith("©")) }) {
                m.diagnostics.add("Missing copyright attribution for $id; supply original licenseFile or copyright")
            }
        }
        if (m.licenses.isEmpty()) m.diagnostics.add("No recognized SPDX identifier")
        if (!m.hasLicense() && m.legal.values.none { it.kind == "REFERENCE LICENSE" }) m.diagnostics.add("Missing license text; supply licenseFile")
    }
}
