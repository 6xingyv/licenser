package com.mocharealm.licenser.metadata

import com.mocharealm.licenser.model.Model
import com.mocharealm.licenser.spdx.LicenseCatalog
import java.io.File
import java.io.InputStream
import java.net.URI
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

internal object Metadata {
    private fun ids(resource: String) = requireNotNull(Metadata::class.java.getResourceAsStream("/com/mocharealm/licenser/$resource")).bufferedReader().useLines { lines -> lines.filter { it.isNotBlank() }.associateBy { it.lowercase(Locale.ROOT) } }
    private val ids = ids("spdx-ids.txt")
    private val exceptions = ids("spdx-exceptions.txt")
    fun expression(s: String): String = try { Expression(s).parse() } catch (_: IllegalArgumentException) { "" }
    private class Expression(s: String) {
        val tokens = Regex("[A-Za-z0-9][A-Za-z0-9.\\-:+]*|[()]|\\S").findAll(s).map { it.value }.toList()
        var i = 0
        fun parse(): String = or().also { require(i == tokens.size) }
        fun eat(s: String): Boolean = if (tokens.getOrNull(i)?.equals(s, true) == true) { i++; true } else false
        fun take(): String = requireNotNull(tokens.getOrNull(i++))
        fun or(): String { var s = and(); while (eat("OR")) s += " OR ${and()}"; return s }
        fun and(): String { var s = atom(); while (eat("AND")) s += " AND ${atom()}"; return s }
        fun atom(): String {
            if (eat("(")) { val s = or(); require(eat(")")); return "($s)" }
            val raw = take()
            var id = ids[raw.lowercase(Locale.ROOT)]
            if (id == null && raw.matches(Regex("(?:DocumentRef-[A-Za-z0-9.-]+:)?LicenseRef-[A-Za-z0-9.-]+"))) id = raw
            if (id == null && raw.endsWith('+')) id = ids[raw.dropLast(1).lowercase(Locale.ROOT)]?.let { if (it.endsWith("-only")) it.replace("-only", "-or-later") else "$it+" }
            val result = requireNotNull(id)
            return if (eat("WITH")) "$result WITH ${requireNotNull(exceptions[take().lowercase(Locale.ROOT)])}" else result
        }
    }
    fun identify(name: String, url: String): String {
        expression(name.trim()).takeIf { it.isNotEmpty() }?.let { return it }
        val n = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
        val u = url.lowercase(Locale.ROOT)
        if ("spdx.org/licenses/" in u) expression(u.substringAfterLast('/').removeSuffix(".html")).takeIf { it.isNotEmpty() }?.let { return it }
        return when {
            n.matches(Regex("(?:the )?apache (?:software )?license(?: version)? 2 0")) || n == "apache 2 0" || u.matches(Regex(".*apache.org/licenses/license-2.0(?:\\.txt|\\.html)?/?")) -> "Apache-2.0"
            n.matches(Regex("(?:the )?mit(?: license)?")) || u.matches(Regex(".*opensource.org/licenses/mit/?")) -> "MIT"
            "bsd" in n && ("3 clause" in n || "three clause" in n) -> "BSD-3-Clause"
            "bsd" in n && ("2 clause" in n || "two clause" in n) -> "BSD-2-Clause"
            "mozilla public license" in n && "2 0" in n -> "MPL-2.0"
            "eclipse public license" in n && "2 0" in n -> "EPL-2.0"
            else -> ""
        }
    }
    fun normalizeScm(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val s = raw.trim().replaceFirst(Regex("(?i)^scm:git:"), "").replaceFirst(Regex("(?i)^scm:"), "").replaceFirst(Regex("^git@([^:]+):"), "ssh://git@$1/")
        return try {
            val u = URI.create(s)
            val host = u.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return ""
            var path = u.path?.replace(Regex("/+"), "/")?.trimEnd('/')?.replace(Regex("(?i)\\.git$"), "") ?: return ""
            if (host in setOf("github.com", "bitbucket.org")) {
                val parts = path.split('/')
                if (parts.size < 3) return ""
                path = "/${parts[1]}/${parts[2]}".replace(Regex("(?i)\\.git$"), "").lowercase(Locale.ROOT)
            }
            if (host == "gitlab.com") path = path.substringBefore("/-/")
            if (path.isBlank() || path == "/") return ""
            val port = if (u.port > 0 && u.port !in setOf(443,22,80)) ":${u.port}" else ""
            "https://$host$port$path"
        } catch (_: IllegalArgumentException) { "" }
    }
    data class Pom(val name: String, val repository: String, val licenses: List<Pair<String,String>>, val parent: Model.Coordinate?, val properties: Map<String,String>)
    private fun Element.children(): Sequence<Element> = generateSequence(firstChild) { it.nextSibling }.filterIsInstance<Element>()
    private fun Element?.child(name: String) = this?.children()?.firstOrNull { (it.localName ?: it.nodeName) == name }
    private fun Element?.text(name: String) = child(name)?.textContent?.trim().orEmpty()
    fun pom(file: File): Pom {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
            isExpandEntityReferences = false
        }
        val root = factory.newDocumentBuilder().parse(file).documentElement
        val parent = root.child("parent")
        val scm = root.child("scm")
        val properties = root.child("properties")?.children()?.associate { it.nodeName to it.textContent.trim() }.orEmpty().toMutableMap()
        for (key in listOf("groupId", "artifactId", "version")) {
            val value = root.text(key).ifEmpty { parent.text(key) }
            properties["project.$key"] = value; properties["pom.$key"] = value
        }
        val licenses = root.child("licenses")?.children()?.filter { (it.localName ?: it.nodeName) == "license" }?.map { it.text("name") to it.text("url") }?.toList().orEmpty()
        return Pom(root.text("name"), scm.text("url").ifBlank { scm.text("connection") }.ifBlank { scm.text("developerConnection") }, licenses,
            parent?.let { Model.Coordinate(it.text("groupId"), it.text("artifactId"), it.text("version")) }, properties)
    }
    fun interpolate(value: String, properties: Map<String,String>): String {
        var text = value
        repeat(10) {
            val next = Regex("\\$\\{([^}]+)}").replace(text) { properties[it.groupValues[1]] ?: it.value }
            if (next == text) return text
            text = next
        }
        return text
    }
    fun applyPom(m: Model.Module, poms: Map<String,File>) {
        var file = poms[m.coordinate.gav()]
        if (file == null) { m.diagnostics.add("No Maven POM found"); return }
        val chain = mutableListOf<Pom>(); val seen = mutableSetOf<String>()
        for (i in 0 until 32) {
            val p = pom(file ?: break); chain.add(p)
            val parent = p.parent ?: break
            if (!seen.add(parent.gav())) break
            file = poms[parent.gav()]
            if (file == null && (p.repository.isBlank() || p.licenses.isEmpty())) m.diagnostics.add("Parent POM unavailable: ${parent.gav()}")
        }
        val props = buildMap { chain.asReversed().forEach { putAll(it.properties) } }
        m.name = interpolate(chain.first().name, props)
        m.repository = chain.firstNotNullOfOrNull { normalizeScm(interpolate(it.repository, props)).takeIf(String::isNotBlank) }.orEmpty()
        chain.firstOrNull { it.licenses.isNotEmpty() }?.licenses?.forEach { (n,u) ->
            val name = interpolate(n, props); val url = interpolate(u, props); val id = identify(name, url)
            m.declared.add(name + if (url.isBlank()) "" else " ($url)")
            if (id.isNotEmpty()) m.licenses.add(id) else m.diagnostics.add("Unrecognized license: $name $url")
        }
    }
    fun scan(m: Model.Module, file: File) {
        if (!file.isFile || file.extension.lowercase(Locale.ROOT) !in setOf("jar", "aar", "klib", "zip")) return
        try {
            ZipFile(file).use { zip ->
                for (e in zip.entries()) {
                    if (e.isDirectory) continue
                    val type = kind(e.name)
                    if (type != null) zip.getInputStream(e).use { readLegal(m, type, it, e.name) }
                    else if (file.extension.equals("aar", true) && (e.name == "classes.jar" || e.name.matches(Regex("libs/[^/]+\\.jar")))) {
                        ZipInputStream(zip.getInputStream(e)).use { stream ->
                            while (true) {
                                val inner = stream.nextEntry ?: break
                                if (!inner.isDirectory) kind(inner.name)?.let { readLegal(m, it, stream, inner.name) }
                            }
                        }
                    }
                }
            }
        } catch (_: ZipException) { m.diagnostics.add("Invalid archive: ${file.name}") }
    }
    fun kind(path: String): String? {
        val base = path.substringAfterLast('/').uppercase(Locale.ROOT)
        return when {
            path.uppercase(Locale.ROOT).startsWith("META-INF/LICENSES/") && base.matches(Regex(".*\\.(?:TXT|MD|LICENSE)")) -> "LICENSE"
            base.matches(Regex("(?:LICENSES?|LICENCE|COPYING|COPYRIGHTS?)(?:[._-].*)?")) -> if (base.startsWith("COPYRIGHT")) "COPYRIGHT" else "LICENSE"
            base.matches(Regex("(?:EXCEPTION|EXCEPTIONS|CLASSPATH[-_ ]EXCEPTION)(?:[._-].*)?")) -> "EXCEPTION"
            base.matches(Regex("(?:NOTICE|NOTICES|DEPENDENCIES|THIRD[-_ ]PARTY[-_ ]NOTICES)(?:[._-].*)?")) -> "NOTICE"
            else -> null
        }
    }
    fun readLegal(m: Model.Module, kind: String, stream: InputStream, entry: String) {
        val bytes = stream.readNBytes(4 * 1024 * 1024 + 1)
        if (bytes.size > 4 * 1024 * 1024) { m.diagnostics.add("Legal entry exceeds 4 MiB: $entry"); return }
        val text = bytes.toString(Charsets.UTF_8)
        if ('\uFFFD' in text || '\u0000' in text) { m.diagnostics.add("Non-UTF-8 legal entry: $entry"); return }
        Regex("(?im)SPDX-License-Identifier:\\s*([^\\r\\n]+)").findAll(text).map { expression(it.groupValues[1].trim()) }.filter { it.isNotEmpty() }.forEach { m.licenses.add(it) }
        if (kind in setOf("LICENSE", "EXCEPTION")) LicenseCatalog.ingest(m, text, true, kind) else m.add(kind, text)
    }
    fun fallback(m: Model.Module) = LicenseCatalog.complete(m)
}
