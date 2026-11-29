package com.mocharealm.licenser.importer

import java.io.File
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/** Conservative XML-to-legacy template converter. Unknown markup fails closed. */
internal object SpdxXml {
    data class Converted(val template: String, val attribution: Boolean)
    private const val NS = "http://www.spdx.org/license"
    private fun Element.tag(): String { require(namespaceURI == NS) { "Unexpected XML namespace" }; return localName }
    private fun Element.nodes() = generateSequence(firstChild) { it.nextSibling }
    private fun Element.children() = nodes().filterIsInstance<Element>()
    private fun Element.attrs() = (0 until attributes.length).map { attributes.item(it).nodeName }.toSet()
    private fun Element.inStandardHeader() =
        generateSequence(parentNode) { it.parentNode }.filterIsInstance<Element>().any { it.tag() == "standardLicenseHeader" }
    private val copyrightName = Regex("copyright(?:Notice)?[0-9]*", RegexOption.IGNORE_CASE)
    private fun quoted(s: String): String {
        require((s.length - s.trimEnd('\\').length) % 2 == 0) { "Unsupported trailing backslash" }
        return "\"${s.replace("\"", "\\\"")}\""
    }
    private fun literal(s: String): String { require("<<" !in s) { "Literal legacy delimiter" }; return s }
    fun convert(path: File, id: String, exception: Boolean = false): Converted {
        require(path.length() <= 1024 * 1024) { "Oversized XML" }
        val raw = path.readBytes()
        require(raw.none { it == 0.toByte() } && !Regex("(?i)<!\\s*(?:DOCTYPE|ENTITY)").containsMatchIn(raw.toString(Charsets.UTF_8))) { "Unsafe XML" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
            isExpandEntityReferences = false
        }
        val root = factory.newDocumentBuilder().parse(raw.inputStream()).documentElement
        require(root.tag() == "SPDXLicenseCollection")
        val node = root.children().filter { it.tag() == (if (exception) "exception" else "license") && it.getAttribute("licenseId") == id }.single()
        val text = node.children().filter { it.tag() == "text" }.single()
        val renderer = Renderer()
        val template = renderer.render(text, 0)
        require(template.isNotBlank())
        return Converted(template, renderer.attribution)
    }
    private class Renderer {
        private var variableCount = 0
        var attribution = false
        fun variable(name: String, original: String, match: String): String {
            // Names are descriptive metadata, not capture identifiers. Real SPDX XML
            // reuses names; an unnamed alt can still be matched by its own regex.
            val occurrence = variableCount++
            val label = name.ifBlank { "__xml_unnamed_$occurrence" }
            return "<<var;name=${quoted(label)};original=${quoted(original)};match=${quoted(match)}>>"
        }
        fun optional(body: String) = "<<beginOptional>>$body<<endOptional>>"
        fun children(node: Element, depth: Int): String = node.nodes().joinToString("") { n -> when (n.nodeType) {
            Node.ELEMENT_NODE -> render(n as Element, depth + 1)
            Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> literal(n.nodeValue.orEmpty())
            Node.COMMENT_NODE -> ""
            else -> throw IllegalArgumentException("Unsupported XML node ${n.nodeType}")
        } }
        fun space(node: Element, body: String, default: String): String {
            val s = if (node.hasAttribute("spacing")) node.getAttribute("spacing") else default
            require(s in setOf("none", "before", "after", "both")) { "Unknown spacing: $s" }
            return (if (s in setOf("before", "both")) " " else "") + body + (if (s in setOf("after", "both")) " " else "")
        }
        fun original(node: Element, depth: Int): String {
            require(depth <= 32)
            return node.nodes().joinToString("") { n -> if (n is Element) {
                require(n.tag() in setOf("br", "p", "list", "item", "bullet") && n.attrs().isEmpty())
                " ${original(n, depth + 1)} "
            } else if (n.nodeType in setOf(Node.TEXT_NODE, Node.CDATA_SECTION_NODE)) n.nodeValue.orEmpty() else "" }
        }
        fun render(node: Element, depth: Int): String {
            require(depth <= 32) { "XML nesting too deep" }
            val attrs = node.attrs()
            return when (val kind = node.tag()) {
                "alt" -> {
                    require(attrs.all { it in setOf("name", "match", "spacing") } && "match" in attrs)
                    val name = node.getAttribute("name")
                    val label = if (copyrightName.matches(name) && node.inStandardHeader()) "__xml_example_copyright" else name
                    space(node, variable(label, original(node, depth), node.getAttribute("match")), "before")
                }
                "optional" -> { require(attrs.all { it == "spacing" }); optional(space(node, children(node, depth), "before")) }
                "titleText", "copyrightText" -> {
                    require(attrs.isEmpty())
                    if (kind == "copyrightText" && !node.inStandardHeader()) attribution = true
                    " ${optional(children(node, depth))} "
                }
                "bullet" -> { require(attrs.isEmpty() && node.children().none()); " ${variable("__xml_bullet_$variableCount", node.textContent, "(?:[-*•‣▪◦]|\\(?[0-9]+(?:\\.[0-9]+)*[.)]?|\\(?[A-Za-z][.)])?")} " }
                "br" -> { require(attrs.isEmpty() && node.children().none() && node.textContent.isBlank()); "\n" }
                "text", "p", "list", "item", "standardLicenseHeader" -> { require(attrs.isEmpty()); "\n${children(node, depth)}\n" }
                else -> throw IllegalArgumentException("Unsupported XML text element: $kind")
            }
        }
    }
}
