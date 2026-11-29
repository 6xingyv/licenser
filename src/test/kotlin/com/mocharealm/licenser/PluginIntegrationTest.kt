package com.mocharealm.licenser

import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PluginIntegrationTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var project: Path

    private fun write(file: String, text: String) {
        val p = project.resolve(file)
        Files.createDirectories(p.parent)
        Files.writeString(p, text)
    }
    private fun module(artifact: String, dependency: String = "") {
        val base = "repo/org/sample/$artifact/1.0/$artifact-1.0"
        write("$base.pom", "<project xmlns='http://maven.apache.org/POM/4.0.0'><modelVersion>4.0.0</modelVersion><groupId>org.sample</groupId><artifactId>$artifact</artifactId><version>1.0</version><name>Sample</name><scm><url>https://github.com/test/sample.git</url></scm><licenses><license><name>Apache License, Version 2.0</name></license></licenses>$dependency</project>")
        ZipOutputStream(Files.newOutputStream(project.resolve("$base.jar"))).use { zip ->
            zip.putNextEntry(ZipEntry("META-INF/NOTICE"))
            zip.write("Copyright 2026 $artifact".toByteArray())
            zip.closeEntry()
        }
    }
    private fun run(vararg args: String) = GradleRunner.create().withProjectDir(project.toFile()).withPluginClasspath().withArguments(*args).build()

    @Test fun transitiveDslPackagingAndCaches() {
        project = folder.newFolder().toPath()
        write("settings.gradle.kts", "rootProject.name = \"fixture\"\nbuildCache { local { directory = file(\"local-cache\") } }\n")
        module("child")
        module("parent", "<dependencies><dependency><groupId>org.sample</groupId><artifactId>child</artifactId><version>1.0</version></dependency></dependencies>")
        write("native/LICENSE", "External license text")
        write("build.gradle.kts", """
            plugins { java; id("com.mocharealm.licenser") }
            repositories { maven { url = uri("repo") } }
            dependencies { implementation("org.sample:parent:1.0") }
            thirdParty {
                packageName = "app.generated"
                className = "ThirdPartyLicenses"
                projects {
                    register("sample") {
                        include("org.sample:*")
                        name = "Sample project"
                    }
                    register("native") {
                        name = "Native"
                        version = "8.0"
                        license("MIT")
                        licenseFile = file("native/LICENSE")
                    }
                }
            }
        """.trimIndent())
        val first = run("jar", "--configuration-cache", "--build-cache", "--offline", "--stacktrace")
        assertEquals(SUCCESS, first.task(":generateThirdPartyLicenses")?.outcome)
        val kotlin = project.resolve("build/generated/thirdParty/kotlin/app/generated/ThirdPartyLicenses.kt")
        val generated = Files.readString(kotlin)
        listOf("Sample project", "\"child\"", "\"parent\"", "8.0").forEach { assertTrue(it in generated) }
        val notices = project.resolve("build/generated/thirdParty/notices/THIRD-PARTY-NOTICES.txt")
        val text = Files.readString(notices)
        assertTrue("Copyright 2026 child" in text)
        assertTrue("Copyright 2026 parent" in text)
        ZipFile(project.resolve("build/libs/fixture.jar").toFile()).use { assertNotNull(it.getEntry("THIRD-PARTY-NOTICES.txt")) }
        val second = run("jar", "--configuration-cache", "--build-cache", "--offline")
        assertTrue("Reusing configuration cache" in second.output)
        assertEquals(UP_TO_DATE, second.task(":generateThirdPartyLicenses")?.outcome)
        Files.delete(kotlin); Files.delete(notices)
        val third = run("jar", "--configuration-cache", "--build-cache", "--offline")
        assertEquals(FROM_CACHE, third.task(":generateThirdPartyLicenses")?.outcome)
        assertEquals(generated, Files.readString(kotlin)); assertEquals(text, Files.readString(notices))
        write("native/LICENSE", "Changed external license text")
        val fourth = run("jar", "--configuration-cache", "--build-cache", "--offline")
        assertEquals(SUCCESS, fourth.task(":generateThirdPartyLicenses")?.outcome)
        assertTrue("Changed external license text" in Files.readString(notices))
    }
}
