package com.mocharealm.licenser

import com.mocharealm.licenser.importer.SpdxXml
import java.io.File
import com.mocharealm.licenser.spdx.SpdxTemplate

object ImportFixture {
    @JvmStatic fun main(args: Array<String>) {
        val root = File(args[0])
        fun put(path: String, value: String) { root.resolve(path).apply { parentFile.mkdirs(); writeText(value) } }
        put("json/licenses.json", """{"licenseListVersion":"fixture","licenses":[{"licenseId":"Fixture-1.0"},{"licenseId":"Xml-Fixture-1.0"}]}""")
        put("json/exceptions.json", """{"licenseListVersion":"fixture","exceptions":[{"licenseExceptionId":"Fixture-exception"}]}""")
        put("json/details/Fixture-1.0.json", """{"licenseId":"Fixture-1.0","licenseText":"Copyright [year] [holder]\n\nPermission is granted to use this work.","standardLicenseTemplate":"<<var;name=\"copyright\";original=\"Copyright [year] [holder]\";match=\"Copyright [0-9]{4} [A-Z][a-z]+\">> Permission is <<beginOptional>>hereby<<endOptional>> granted to use this work."}""")
        put("json/exceptions/Fixture-exception.json", """{"licenseExceptionId":"Fixture-exception","licenseExceptionText":"Exception allows linking to [name].","licenseExceptionTemplate":"Exception allows linking to <<var;name=\"name\";original=\"[name]\";match=\"[A-Z][a-z]+\">>."}""")
        put("json/details/Xml-Fixture-1.0.json", """{"licenseId":"Xml-Fixture-1.0","licenseText":"Fixture License\nCopyright [year] [holder]\n1. Permission is granted to Alice.\n2. Redistribution is authorized.","standardLicenseTemplate":"Unrelated legacy fixture."}""")
        put("license-list-XML/src/Xml-Fixture-1.0.xml", """<SPDXLicenseCollection xmlns="http://www.spdx.org/license"><license licenseId="Xml-Fixture-1.0" name="Fixture"><notes>Not part of the license.</notes><text><titleText>Fixture License</titleText><copyrightText>Copyright [year] [holder]</copyrightText><list><item><bullet>1.</bullet>Permission is <optional>hereby</optional> granted to <alt name="holder" match="[A-Z][a-z]+">Alice</alt>.</item><item><bullet>2.</bullet>Redistribution is authorized.</item></list></text></license></SPDXLicenseCollection>""")
        put("license-list-XML/src/exceptions/Fixture-exception.xml", """<SPDXLicenseCollection xmlns="http://www.spdx.org/license"><exception licenseId="Fixture-exception" name="Fixture exception"><text>Exception allows linking to <alt name="name" match="[A-Z][a-z]+">[name]</alt>.</text></exception></SPDXLicenseCollection>""")
        val file = root.resolve("test.xml")
        fun write(inner: String) = file.writeText("""<SPDXLicenseCollection xmlns="http://www.spdx.org/license"><license licenseId="Test" name="Test"><text>$inner</text></license></SPDXLicenseCollection>""")
        write("""A<alt name="comma" match=",|" spacing="none">,</alt> B<optional spacing="none">s</optional>.""")
        val converted = SpdxXml.convert(file, "Test").template
        check("A<<var;" in converted && ">> B<<beginOptional>>s<<endOptional>>." in converted)
        for (bad in listOf("A<unknown>Must be preserved</unknown> B", """A<alt name="x" match="a" spacing="invalid">a</alt> B""")) {
            write(bad); check(runCatching { SpdxXml.convert(file, "Test") }.isFailure)
        }
        write("""Start <alt name="holder" match="[A-Z][a-z]+">Alice</alt>; end <alt name="holder" match="[0-9]+">42</alt>.""")
        val duplicate = SpdxTemplate.compile(SpdxXml.convert(file, "Test").template)
        check(duplicate.match("Start Bob; end 42.")!!.variables["holder"] == listOf("Bob", "42"))
        check(duplicate.match("Start Bob; end Alice.") == null)
        write("""Start <alt match="[A-Z][a-z]+">Alice</alt>; end <alt name="" match="[0-9]+">42</alt>.""")
        val unnamed = SpdxTemplate.compile(SpdxXml.convert(file, "Test").template)
        check(unnamed.match("Start Bob; end 42.")!!.captures.map { it.value } == listOf("Bob", "42"))
        // XML formatting introduces padding before inline alternatives and optional suffixes.
        write("""<p>Use the "<alt name="material" match="Software|Materials">Software</alt>" and<optional>/or</optional> distribute it.</p>""")
        val inline = SpdxTemplate.compile(SpdxXml.convert(file, "Test").template)
        check(inline.match("Use the \"Software\" and/or distribute it.") != null)
        check(inline.match("Use the \"Materials\" and distribute it.") != null)
        check(inline.match("Use the \"Software\" and/ordistribute it.") == null)
        check(inline.match("Use the \"Software\" and/or distribute it. Extra restriction.") == null)
        write("""<p>Copyright <optional spacing="none">&lt;</optional><alt name="year" match="year|yyyy">year</alt><optional spacing="none">&gt;</optional> holder.</p>""")
        val brackets = SpdxTemplate.compile(SpdxXml.convert(file, "Test").template)
        check(brackets.match("Copyright <year> holder.") != null)
        check(brackets.match("Copyright yyyy holder.") != null)
        write("""<p>Permission is granted.</p><optional><standardLicenseHeader><p>Copyright <alt name="copyright" match=".+">[holder]</alt></p></standardLicenseHeader></optional>""")
        val appendix = SpdxXml.convert(file, "Test")
        val appendixTemplate = SpdxTemplate.compile(appendix.template)
        check(!appendix.attribution && !appendixTemplate.hasAttributionVariables() && !appendixTemplate.hasNonAttributionVariables())
        check(appendixTemplate.match("Permission is granted. Copyright Example") != null)
        file.writeText("""<!DOCTYPE SPDXLicenseCollection [<!ENTITY x "test">]><SPDXLicenseCollection/>""")
        check(runCatching { SpdxXml.convert(file, "Test") }.isFailure)
        println("XML converter security and spacing checks passed.")
    }
}
