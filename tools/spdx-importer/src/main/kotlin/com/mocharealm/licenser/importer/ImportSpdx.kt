package com.mocharealm.licenser.importer

import java.io.File

object ImportSpdx {
    data class Options(val checkout: File, val output: File, val xmlRoot: File? = null, val requireXml: Boolean = false, val equivalentWords: File? = null)
    private data class Format(val listing: String, val key: String, val folder: String, val field: String, val template: String, val exception: Boolean)
    private data class Entry(val kind: String, val body: String, val exception: Boolean, val template: String)
    private val formats = listOf(Format("licenses", "licenseId", "details", "licenseText", "standardLicenseTemplate", false), Format("exceptions", "licenseExceptionId", "exceptions", "licenseExceptionText", "licenseExceptionTemplate", true))
    private fun clean(s: String) = s.replace("\r\n", "\n").replace('\r', '\n').trim() + "\n"
    private fun read(file: File) = Json.parse(file.readText())
    private fun Map<String, Any?>.string(key: String) = this[key] as? String ?: throw IllegalArgumentException("Missing string: $key")
    private fun classify(template: String, exception: Boolean): String = when {
        exception -> if ("<<var;" in template) "exception-variable" else "exception"
        Regex("(?i)<<var;[^>]*?name\\s*=\\s*\"?copyright(?:Notice)?[0-9]*\"?(?:;|>)").containsMatchIn(template) -> "attribution"
        "<<var;" in template -> "fixed-variable"
        else -> "fixed"
    }
    fun run(options: Options) {
        val json = options.checkout.resolve("json")
        val data = sortedMapOf<String, Entry>()
        val ids = linkedMapOf<String, List<String>>()
        val roots = options.xmlRoot?.let(::listOf) ?: listOf(options.checkout.resolve("license-list-XML"), options.checkout)
        val errors = mutableListOf<String>(); var converted = 0; var version: String? = null
        for (format in formats) {
            val listing = read(json.resolve("${format.listing}.json"))
            val v = listing.string("licenseListVersion")
            require(version == null || version == v) { "SPDX versions differ" }; version = v
            val list = listing[format.listing] as? List<*> ?: error("Missing listing")
            val group = mutableListOf<String>()
            for (item in list) {
                val id = (item as? Map<*, *>)?.get(format.key) as? String ?: error("Missing SPDX ID")
                require(id.matches(Regex("[A-Za-z0-9][A-Za-z0-9.\\-+]*")) && id !in data) { "Invalid/duplicate SPDX ID: $id" }
                val detail = read(json.resolve("${format.folder}/$id.json")); require(detail.string(format.key) == id)
                val text = clean(detail.string(format.field)); require(text.isNotBlank())
                var template = detail[format.template] as? String ?: ""
                var kind = classify(template, format.exception)
                val xml = roots.asSequence().flatMap { sequenceOf(it.resolve("src"), it) }.flatMap { folder ->
                    if (format.exception) sequenceOf(folder.resolve("exceptions/$id.xml"), folder.resolve("$id.xml")) else sequenceOf(folder.resolve("$id.xml"))
                }.firstOrNull { it.isFile }
                if (xml != null) try {
                    val parsed = SpdxXml.convert(xml, id, format.exception); template = parsed.template
                    kind = if (parsed.attribution && !format.exception) "attribution" else classify(template, format.exception); converted++
                } catch (e: Exception) { errors.add("$id: ${e.message}") }
                else if (options.requireXml) errors.add("$id: XML missing")
                data[id] = Entry(kind, text, format.exception, template); group.add(id)
            }
            ids[format.listing] = group.sorted()
        }
        errors.forEach { System.err.println("XML fallback: $it") }
        require(!options.requireXml || errors.isEmpty()) { "${errors.size} XML templates unavailable or unsupported" }
        val words = options.equivalentWords ?: roots.map { it.resolve("equivalentwords.txt") }.firstOrNull { it.isFile }
        val equivalent = words?.readText()?.let(::clean)
        val out = options.output
        fun write(path: String, text: String) { out.resolve(path).apply { parentFile.mkdirs(); writeText(text) } }
        val rows = buildString {
            for ((id, entry) in data) {
                val path = "${if (entry.exception) "exceptions" else "licenses"}/$id.txt"; write(path, entry.body)
                val templatePath = if (entry.template.isBlank()) "" else "templates/$id.txt".also { write(it, entry.template) }
                append("$id\t${entry.kind}\t$path\t$templatePath\n")
            }
        }
        write("catalog.tsv", rows)
        write("spdx-ids.txt", ids.getValue("licenses").joinToString("\n", postfix = "\n"))
        write("spdx-exceptions.txt", ids.getValue("exceptions").joinToString("\n", postfix = "\n"))
        write("spdx-version.txt", "$version\n")
        equivalent?.let { write("equivalentwords.txt", it) }
        println("XML converted: $converted; XML fallbacks: ${errors.size}")
        println("Imported ${ids.getValue("licenses").size} licenses and ${ids.getValue("exceptions").size} exceptions (SPDX $version)")
    }
    @JvmStatic fun main(args: Array<String>) {
        require(args.isNotEmpty()) { "Usage: ImportSpdx <license-list-data> [--output DIR] [--xml-root DIR] [--require-xml] [--equivalent-words FILE]" }
        var options = Options(File(args[0]), File("src/main/resources/com/mocharealm/licenser"))
        var i = 1
        while (i < args.size) when (val flag = args[i++]) {
            "--output" -> options = options.copy(output = File(args[i++]))
            "--xml-root" -> options = options.copy(xmlRoot = File(args[i++]))
            "--require-xml" -> options = options.copy(requireXml = true)
            "--equivalent-words" -> options = options.copy(equivalentWords = File(args[i++]))
            else -> error("Unknown option: $flag")
        }
        run(options)
    }
}
