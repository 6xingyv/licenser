package com.mocharealm.licenser

import com.mocharealm.licenser.spdx.LicenseCatalog
import java.io.File
import kotlin.system.exitProcess

object CatalogAudit {
    @JvmStatic fun main(args: Array<String>) {
        val fixtureDir = args.firstOrNull()?.let(::File)
        require(fixtureDir == null || fixtureDir.isDirectory) { "Missing fixture directory: $fixtureDir" }
        var compiled = 0
        var fixtures = 0
        var missingFixtures = 0
        var errors = 0

        val entries = LicenseCatalog.entries()
        for (entry in entries) {
            val template = entry.template
            if (template == null) {
                System.err.println("NO TEMPLATE: ${entry.id}: ${entry.templateError ?: "No template resource"}")
                errors++
                continue
            }
            compiled++
            if (!template.matchesOriginalRules()) {
                System.err.println("XML RULE MISMATCH: ${entry.id}")
                errors++
            }
            if (!LicenseCatalog.matchesTemplate(entry, entry.body)) {
                System.err.println("REFERENCE MISMATCH: ${entry.id}")
                errors++
            }
            if (fixtureDir == null) continue

            val file = fixture(fixtureDir, entry.id)
            if (file == null) {
                System.err.println("NO FIXTURE: ${entry.id}")
                missingFixtures++
                continue
            }
            fixtures++
            val text = file.readText()
            if (!template.publishedFormsMatchSources(entry.body, text)) {
                System.err.println("PUBLISHED FORM MISMATCH: ${entry.id}")
                errors++
            }
            if (!LicenseCatalog.matchesTemplate(entry, text)) {
                System.err.println("FIXTURE MISMATCH: ${entry.id}")
                errors++
            }
        }
        println("entries=${entries.size} compiled=$compiled fixtures=$fixtures missingFixtures=$missingFixtures errors=$errors")
        if (errors > 0 || missingFixtures > 0 || entries.isEmpty()) exitProcess(1)
    }

    private fun fixture(directory: File, id: String): File? {
        val direct = directory.resolve("$id.txt")
        if (direct.isFile) return direct

        // The upstream generator fixtures use this spelling for deprecated IDs.
        val legacyId = if (id == "wxWindows") "WXwindows" else id
        return directory.resolve("depreciate_$legacyId.txt").takeIf(File::isFile)
    }
}
