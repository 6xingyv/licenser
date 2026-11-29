package com.mocharealm.licenser

import com.mocharealm.licenser.model.Model
import com.mocharealm.licenser.metadata.Metadata
import com.mocharealm.licenser.spdx.SpdxTemplate
import com.mocharealm.licenser.spdx.LicenseCatalog
import com.mocharealm.licenser.generation.Generator
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object CoreSmoke {
    private fun check(value: Boolean, message: String) { kotlin.check(value) { message } }
    @JvmStatic fun main(args: Array<String>) {
    val tmp = Path.of(args[0]);Files.createDirectories(tmp);
        check(Metadata.normalizeScm("scm:git:git@GitHub.com:Org/Repo.git").equals("https://github.com/org/repo"),"SSH normalization");
        check(Metadata.normalizeScm("https://github.com/Org/Repo/tree/main").equals("https://github.com/org/repo"),"web normalization");
        check(Metadata.expression("(mit OR Apache-2.0) AND GPL-2.0-only WITH Classpath-exception-2.0").equals("(MIT OR Apache-2.0) AND GPL-2.0-only WITH Classpath-exception-2.0"),"SPDX grammar");
        check(Metadata.expression("MIT OR nonsense").isEmpty(),"invalid SPDX");
        val template=SpdxTemplate.compile("Permission <<beginOptional;name=title>> is <<beginOptional>> hereby <<endOptional>> granted <<endOptional>> to <<var;name=holder;original=Alice;match=[A-Z][a-z]+>>; code <<var;name=code;original=1;match=\\d+>>.");
        check(template.match("Permission to Bob; code 12.")!!.variables["holder"] == listOf("Bob"),"optional omitted");
        check(template.match("Permission is hereby granted to Alice; code 7.") != null,"nested optional present");
        check(template.match("Permission is granted to Alice; code 7.") != null,"nested optional omitted");
        check(template.match("Permissionto Alice; code 7.") == null,"word boundary");
        check(template.matchNormalized("Permission to alice; code 7.") == null,"strict regex constraint");
        check(template.match("Permission to alice; code 7.") != null,"case-insensitive identification");
        check(template.match("Permission to Alice; code x.") == null,"regex digits");
        check(template.match("Permission to Alice; code 7. Extra restriction.") == null,"full document only");
        val repeated = SpdxTemplate.compile("Start <<var;name=holder;original=Alice;match=[A-Za-z]+>>; <<beginOptional>>optional <<var;name=holder;original=X;match=X>>; <<endOptional>>end <<var;name=holder;original=42;match=\\d+>>.")
        val repeatedMatch = repeated.match("Start Bob; end 42.")!!
        check(repeatedMatch.variables["holder"] == listOf("Bob", "42"), "repeated names preserve both captures")
        check(repeatedMatch.captures.map { it.occurrence } == listOf(0, 2), "omitted optional does not renumber captures")
        check(repeated.match("Start Bob; optional X; end 42.")!!.variables["holder"] == listOf("Bob", "X", "42"), "repeated names and present optional")
        check(repeated.match("Start Bob; end Alice.") == null, "each occurrence has independent constraint")
        val quoted=SpdxTemplate.compile("Begin <<var;name=field;original=\"a;b>>c\";match=\"a\\;b>>c\">> end.");
        check(quoted.match("Begin a;b>>c end.") != null,"quoted escaped separators and markup delimiters");
        val emptyOptional=SpdxTemplate.compile("<<beginOptional>>Heading<<endOptional>> Text. <<beginOptional>>Tail<<endOptional>>");
        check(emptyOptional.match("Text.") != null,"optional at both document edges");
        for (bad in listOf("x <<beginOptional>> y", "x <<endOptional>>", "<<var;name=x;original=x>>", "<<var;name=x;original=x;match=[>>", "<<var;name=x;original=x;match=(a)\\1>>")) {
            val rejected = runCatching { SpdxTemplate.compile(bad) }.exceptionOrNull() is IllegalArgumentException
            check(rejected,"malformed/unsupported template: "+bad);
        }
        val expensive=SpdxTemplate.compile("Start <<var;name=x;original=x;match=(a+)+>> End");
        check(expensive.match("Start "+"a".repeat(10000)+"! End") == null,"bounded pathological regex");
        val equivalents=SpdxTemplate.compile("The organization may sublicense the software — see https://example.org/terms; \"license\".");
        check(equivalents.match("THE ORGANISATION MAY SUB-LICENSE THE SOFTWARE - SEE http://example.org/terms; ‘LICENCE’.") != null,"matching-only punctuation/spelling/case/protocol equivalences");
        check(equivalents.match("The organization may NOT sublicense the software — see https://example.org/terms; \"license\".") == null,"negative grant not equivalent");
        check(equivalents.match("// The organization may sublicense the software —\n// see https://example.org/terms; \"license\".") != null,"uniform line comments");
        check(equivalents.match("The organization may sublicense the software —\n// see https://example.org/terms; \"license\".") == null,"mixed comment prefix not discarded");
        check(equivalents.match("/*\n * The organization may sublicense the software —\n * see https://example.org/terms; \"license\".\n */") != null,"block comment");
        check(equivalents.match("The organization may sublicense the software —\n====\nsee https://example.org/terms; \"license\".") != null,"whole-line visual separators");
        check(equivalents.match("The organization may sublicense the software — see https://example.org/terms, \"license\".") == null,"ordinary punctuation is significant");
        val texQuotes = SpdxTemplate.compile("The work is provided ``AS IS''.")
        check(texQuotes.match("The work is provided \"AS IS\".") != null, "legacy paired quotation marks")
        val longBody = ("A person may distribute this work subject to the conditions. ").repeat(700).trim()
        val longTemplate = SpdxTemplate.compile("Start $longBody End.")
        check(longTemplate.match("Start $longBody End.") != null, "long fixed document must not exhaust regex stack")
        check(longTemplate.match("Start $longBody End. Added clause.") == null, "long document still matched in full")
        val afmparse = checkNotNull(LicenseCatalog.entry("Afmparse"))
        val afmparseTemplate = checkNotNull(afmparse.template)
        check(afmparseTemplate.match(afmparse.body) != null, "match published Afmparse text")
        check(afmparseTemplate.match(afmparse.body.replace("PostScript,and", "PostScript, and")) != null,
            "match original Afmparse XML text")
        check(afmparseTemplate.match(afmparse.body + "\nAll redistribution is prohibited.") == null,
            "published forms still require a whole-document match")
        val fixed=Model.Module(Model.Coordinate("test","fixed","1"));
        val fixedVariant=LicenseCatalog.entry("Apache-2.0")!!.body.uppercase(Locale.ROOT);
        LicenseCatalog.ingest(fixed,fixedVariant);
        check(fixed.matchedTexts.contains("Apache-2.0") && fixed.legal.values.any { x -> x.body.equals(fixedVariant) },"relaxed fixed body recognized and preserved");
        val bsd=Model.Module(Model.Coordinate("test","named-bsd","1"));
        val namedBody=LicenseCatalog.entry("BSD-3-Clause")!!.body.substringAfter("\n\n")
            .replace("the name of the copyright holder", "the name of Example Foundation");
        LicenseCatalog.ingest(bsd,"Copyright (c) 2025 Alice\n\n"+namedBody);
        check(bsd.matchedTexts.contains("BSD-3-Clause"),"named BSD clause recognized");
        check(bsd.legal.values.any { x -> x.kind.equals("LICENSE")&&x.body.equals(namedBody) },"named clause preserved verbatim");
        Metadata.fallback(bsd);check(bsd.diagnostics.isEmpty(),"matched variant must not be treated as raw: "+bsd.diagnostics);
        val bsd2=Model.Module(Model.Coordinate("test","named-bsd2","1"));
        LicenseCatalog.ingest(bsd2,"Copyright (c) 2026 Bob\n\n"+namedBody);
        check(bsd2.legal.values.any { x -> x.kind.equals("LICENSE")&&x.body.equals(namedBody) },"same variant body deduplicates");
        val bsd3=Model.Module(Model.Coordinate("test","named-bsd3","1"));
        val distinct=namedBody.replace("Example Foundation","Different Foundation");
        LicenseCatalog.ingest(bsd3,"Copyright (c) 2026 Bob\n\n"+distinct);
        check(bsd3.legal.values.any { x -> x.kind.equals("LICENSE")&&x.body.equals(distinct) },"different named clauses must stay distinct");
        val titledMit = Model.Module(Model.Coordinate("test", "titled-mit", "1"))
        val titledMitText = LicenseCatalog.entry("MIT")!!.body
            .replace("Copyright (c) <year> <copyright holders>", "Copyright (c) 2026 Example Foundation")
        LicenseCatalog.ingest(titledMit, titledMitText)
        check("MIT" in titledMit.matchedTexts, "identify MIT with copyright below the title")
        check(titledMit.legal.values.any {
            it.kind == "LICENSE HEADER [MIT]" && "Copyright (c) 2026 Example Foundation" in it.body
        }, "retain copyright below the title")
        check(titledMit.legal.values.any { it.kind == "LICENSE" && it.body.startsWith("MIT License") },
            "retain the title in the license text")
        val embedded=Model.Module(Model.Coordinate("test","embedded-preamble","1"));
        val embeddedText="Copyright (c) Alice\nAdditional restriction.\n\n"+LicenseCatalog.entry("MIT")!!.body;
        LicenseCatalog.ingest(embedded,embeddedText);
        check(embedded.matchedTexts.isEmpty(),"unrelated clause after copyright is not matched");
        val preamble=Model.Module(Model.Coordinate("test","preamble","1"));
        val customPreamble="Extra restriction.\nCopyright (c) Alice\n\n"+LicenseCatalog.entry("MIT")!!.body;
        LicenseCatalog.ingest(preamble,customPreamble);
        check(preamble.matchedTexts.isEmpty()&&preamble.legal.values.any { x -> x.body.equals(customPreamble) },"arbitrary preamble is not attribution");
        for (id in listOf("MIT","BSD-2-Clause","BSD-3-Clause","ISC","Zlib")) {
            val a=Model.Module(Model.Coordinate("test","a","1"));
            val b=Model.Module(Model.Coordinate("test","b","1"));
            val body=LicenseCatalog.entry(id)!!.body.lineSequence()
                .filterNot { it.startsWith("Copyright") && "<year>" in it }
                .joinToString("\n");
            LicenseCatalog.ingest(a,"Copyright (c) 2025 Alice\n\n"+body);
            LicenseCatalog.ingest(b,"Copyright (c) 2026 Bob\n\n"+body.replace("\n"," "));
            check(a.licenses.contains(id)&&b.licenses.contains(id),"identify "+id);
            check(a.legal.values.any { x -> x.body.contains("Alice") },"retain copyright "+id);
            check(a.legal.values.filter { x -> x.kind.equals("LICENSE") }.first().hash().equals(b.legal.values.filter { x -> x.kind.equals("LICENSE") }.first().hash()),"merge "+id);
            Metadata.fallback(a);Metadata.fallback(b);check(a.diagnostics.isEmpty()&&b.diagnostics.isEmpty(),"complete "+id);
            val custom=Model.Module(Model.Coordinate("test","modified","1"));
            val modified="Copyright (c) Alice\n"+body+"\nAdditional restriction.";
            LicenseCatalog.ingest(custom,modified);check(custom.legal.values.any { x -> x.body.equals(modified) },"modified text retained "+id);
            check(custom.matchedTexts.isEmpty(),"modified text not matched "+id);
        }
        val compound=Model.Module(Model.Coordinate("test","compound","1"));
        compound.licenses.add("(MIT OR Apache-2.0) AND GPL-2.0-only WITH Classpath-exception-2.0");
        compound.add("COPYRIGHT","Copyright (c) Example");
        LicenseCatalog.ingest(compound,"Copyright (c) Example\n\n"+LicenseCatalog.entry("MIT")!!.body);
        Metadata.fallback(compound);
        check(compound.licenses.size==1,"do not flatten declared expression");
        for (id in listOf("MIT","Apache-2.0","GPL-2.0-only","Classpath-exception-2.0"))check(compound.legal.values.any { x -> x.body.equals(LicenseCatalog.entry(id)!!.body) },"complete compound "+id);
        check(compound.diagnostics == setOf("Template has variable terms for GPL-2.0-only; verify against original licenseFile"),
            "compound coverage: "+compound.diagnostics);
        val lgpl=Model.Module(Model.Coordinate("test","lgpl","1"));lgpl.licenses.add("LGPL-3.0-or-later");Metadata.fallback(lgpl);
        check(lgpl.legal.values.any { x -> x.body.equals(LicenseCatalog.entry("GPL-3.0-only")!!.body) },"LGPL3 companion GPL3");
        val missing=Model.Module(Model.Coordinate("test","unknown","1"));missing.licenses.add("MIT AND GPL-2.0-only WITH LLVM-exception");Metadata.fallback(missing);
        check(missing.diagnostics.any { x -> x.contains("LLVM-exception") },"missing exception warning");
        check(missing.diagnostics.any { x -> x.contains("Missing copyright") },"missing copyright warning");
        val unknown=Model.Module(Model.Coordinate("test","custom","1"));unknown.licenses.add("LicenseRef-Example");LicenseCatalog.ingest(unknown,"Custom license terms");Metadata.fallback(unknown);check(unknown.diagnostics.isEmpty(),"explicit custom license");
        val modules=sortedMapOf<Model.Coordinate,Model.Module>();
        for (suffix in listOf("jvm","iosarm64")){
            val coord=Model.Coordinate("org.sample","sample-"+suffix,"1.2.3");val m=Model.Module(coord);m.aliases.add("org.sample:sample");m.targets.add(suffix);m.direct.add(suffix);
            val pom=tmp.resolve(suffix+".pom");Files.writeString(pom,"<project><name>Sample</name><scm><url>https://github.com/Org/Repo.git</url></scm><licenses><license><name>MIT License</name></license></licenses></project>");Metadata.applyPom(m,mapOf(coord.gav() to pom.toFile()));
            val jar=tmp.resolve(suffix+".jar");ZipOutputStream(Files.newOutputStream(jar)).use { zip -> zip.putNextEntry(ZipEntry("META-INF/LICENSE"));zip.write(("Copyright (c) "+suffix+"\n\n"+LicenseCatalog.entry("MIT")!!.body).toByteArray(Charsets.UTF_8));zip.closeEntry();zip.putNextEntry(ZipEntry("META-INF/NOTICE"));zip.write(("Notice "+suffix).toByteArray());zip.closeEntry();}
            Metadata.scan(m,jar.toFile());modules.put(coord,m);
        }
        val c=Model.Coordinate("org.sample","unrelated","2");val m=Model.Module(c);m.repository="https://github.com/other/project";m.licenses.add("Apache-2.0");
        modules.put(c,m);
        val manual=tmp.resolve("manual.txt");Files.writeString(manual,"External legal text");
        val rule=Generator.Rule("native","Native \$ \"test\"", "8.0", "https://github.com/example/native",listOf(),listOf("MIT"),listOf("Copyright 2026"),listOf(manual.toFile()),listOf());
        val result=Generator.group(modules,listOf(rule),listOf());check(result.projects.size==3,"SCM grouping and external rule");
        val shared=result.projects.filter { p -> p.modules.size==2 }.first();check(shared.modules.all { x -> x.logical.equals("org.sample:sample") },"variant normalization");
        val notice=Generator.notices(result);check(notice.contains("Copyright (c) jvm")&&notice.contains("Copyright (c) iosarm64")&&notice.contains("Notice jvm"),"attribution preserved");check(notice.indexOf("Permission is hereby granted")==notice.lastIndexOf("Permission is hereby granted"),"MIT body deduplication");
        check(notice.contains("Apache License"),"canonical fallback");
        check(result.warnings.toSet() == setOf(
            "external:native:8.0: Template has variable terms for MIT; verify against original licenseFile",
            "external:native:8.0: Unverified supplied license text for MIT; canonical reference included separately"
        ),"unexpected warnings: "+result.warnings);
        val kotlin=Generator.kotlin(result,"app.generated","ThirdPartyLicenses");check(kotlin.equals(Generator.kotlin(result,"app.generated","ThirdPartyLicenses")),"deterministic output");
        Model.write(tmp.resolve("ThirdPartyLicenses.kt"),kotlin);Model.write(tmp.resolve("THIRD-PARTY-NOTICES.txt"),notice);
        println("Core smoke checks passed.")
    }
}
