package com.mocharealm.licenser.spdx

import com.mocharealm.licenser.model.Model

/** Exact forms published alongside the XML source, expressed as edits to its original text. */
internal object SpdxPublishedForms {
    data class Edit(val start: Int, val removed: Int, val replacement: String)

    data class Form(val id: String, val origin: String, val originalHash: String, val edits: List<Edit>) {
        fun render(original: String): String {
            require(Model.sha(original) == originalHash) { "SPDX $origin form for $id refers to a different XML template" }
            val tokens = original.split(' ')
            val result = mutableListOf<String>()
            var cursor = 0
            for (edit in edits) {
                require(edit.start in cursor..tokens.size && edit.removed in 0..(tokens.size - edit.start)) {
                    "Invalid SPDX $origin form edit for $id at word ${edit.start}"
                }
                result.addAll(tokens.subList(cursor, edit.start))
                if (edit.replacement.isNotEmpty()) result.add(edit.replacement)
                cursor = edit.start + edit.removed
            }
            result.addAll(tokens.subList(cursor, tokens.size))
            val rendered = result.joinToString(" ")
            require(rendered.isNotBlank() && rendered != original) { "Empty or unchanged SPDX $origin form for $id" }
            return rendered
        }
    }

    fun read(index: String, catalogVersion: String): Map<String, List<Form>> {
        val lines = index.lineSequence().filter { it.isNotBlank() && !it.startsWith('#') }.iterator()
        require(lines.hasNext()) { "Missing SPDX published forms version" }
        if (lines.next() != catalogVersion) return emptyMap()

        val forms = mutableListOf<Form>()
        var edits: MutableList<Edit>? = null
        val keys = mutableSetOf<Pair<String, String>>()
        val hash = Regex("[0-9a-f]{64}")
        for (line in lines) {
            val fields = line.split('\t')
            if (fields.first() == "@") {
                require(fields.size == 4) { "Invalid SPDX published form header: $line" }
                val (_, id, origin, originalHash) = fields
                require(id.isNotBlank() && origin in setOf("publisher", "generator") &&
                    hash.matches(originalHash) && keys.add(id to origin)) { "Invalid or duplicate SPDX published form: $line" }
                val next = mutableListOf<Edit>()
                forms.add(Form(id, origin, originalHash, next))
                edits = next
            } else {
                val current = requireNotNull(edits) { "SPDX published form edit before header" }
                require(fields.size == 3) { "Invalid SPDX published form edit: $line" }
                val (start, removed, replacement) = fields
                current.add(Edit(start.toInt(), removed.toInt(), replacement))
            }
        }
        require(forms.isNotEmpty() && forms.all { it.edits.isNotEmpty() }) { "SPDX published form without edits" }
        return forms.groupBy { it.id }
    }
}
