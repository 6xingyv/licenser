package com.mocharealm.licenser

import com.mocharealm.licenser.model.Model
import com.mocharealm.licenser.spdx.LicenseCatalog
object ImportedTemplateSmoke {
    private fun module(text: String) = Model.Module(Model.Coordinate("fixture", "library", "1")).also { LicenseCatalog.ingest(it, text) }
    @JvmStatic fun main(args: Array<String>) {
        val a = module("Copyright 2024 Alice\n\nPermission is granted to use this work.")
        val b = module("Copyright 2025 Bob\n\nPermission is granted to use this work.")
        check("Fixture-1.0" in a.matchedTexts && "Fixture-1.0" in b.matchedTexts)
        check(a.legal.values.any { "Alice" in it.body })
        check(a.legal.values.first { it.kind == "LICENSE" }.hash() == b.legal.values.first { it.kind == "LICENSE" }.hash())
        check(module("Copyright arbitrary invalid year\n\nPermission is granted to use this work.").matchedTexts.isEmpty())
        val optional = module("Copyright 2024 Alice\n\nPermission is hereby granted to use this work.")
        check("Fixture-1.0" in optional.matchedTexts && optional.legal.values.any { "hereby" in it.body })
        check(module("Copyright 2024 Alice\n\nPermission is granted to use this work. Additional clause.").matchedTexts.isEmpty())
        val exception = module("Exception allows linking to Example.")
        check("Fixture-exception" in exception.matchedTexts && exception.legal.values.any { it.kind == "EXCEPTION" && "Example" in it.body })
        println("Imported SPDX template integration checks passed.")
    }
}
