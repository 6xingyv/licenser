package com.mocharealm.licenser

import com.mocharealm.licenser.model.Model
import com.mocharealm.licenser.spdx.LicenseCatalog
object XmlTemplateSmoke {
    @JvmStatic fun main(args: Array<String>) {
        val entry = requireNotNull(LicenseCatalog.entry("Xml-Fixture-1.0"))
        val t = requireNotNull(entry.template)
        check(t.match("Fixture License\nCopyright [year] [holder]\n1. Permission is granted to Alice.\n2. Redistribution is authorized.") != null)
        check(t.match("Permission is hereby granted to Bob.\n* Redistribution is authorised.") != null)
        check(t.match("Permission is granted to Bob. Redistribution is not authorized.") == null)
        check(t.match("Permission is granted to Bob. Redistribution is authorized. Additional restrictions apply.") == null)
        check(t.match("Permission is granted to Bob. Redistribution is authorized,") == null)
        val m = Model.Module(Model.Coordinate("test", "xml", "1"))
        val raw = "Copyright 2026 Alice\n\nPermission is granted to Bob.\nRedistribution is authorised."
        LicenseCatalog.ingest(m, raw)
        check(entry.id in m.matchedTexts)
        check(m.legal.values.any { "2026 Alice" in it.body })
        check(m.legal.values.any { "authorised" in it.body })
        check(LicenseCatalog.entry("Fixture-exception")!!.template!!.match("Exception allows linking to Example.") != null)
        println("XML import/matching checks passed.")
    }
}
