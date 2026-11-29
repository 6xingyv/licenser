package com.mocharealm.licenser

import com.mocharealm.licenser.catalog.ProjectCatalog
import com.mocharealm.licenser.generation.Generator
import com.mocharealm.licenser.metadata.Metadata
import com.mocharealm.licenser.model.Model
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProjectCatalogTest {
    @Test fun matchesPublishedCoordinates() {
        val entries = mapOf(
            "androidx.core:core-ktx:1" to "androidx",
            "androidx.media3:media3-exoplayer:1" to "androidx-media3",
            "org.jetbrains.compose.runtime:runtime:1" to "compose-multiplatform",
            "org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:1" to "compose-multiplatform",
            "io.coil-kt.coil3:coil-compose:1" to "coil",
            "io.insert-koin:koin-core:1" to "koin",
            "app.cash.sqldelight:runtime:1" to "sqldelight",
            "com.google.devtools.ksp:symbol-processing-api:1" to "ksp",
            "org.jetbrains.kotlinx:kotlinx-coroutines:1" to "kotlinx-coroutines",
            "org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1" to "kotlinx-coroutines",
        )
        for ((gav, id) in entries) {
            assertEquals(gav, id, ProjectCatalog.find(Model.Coordinate.parse(gav), "")?.id)
        }
        assertNull(ProjectCatalog.find(Model.Coordinate.parse("org.jetbrains.kotlinx:kotlinx-coroutinesother:1"), ""))
    }

    @Test fun usesCatalogAndAutomaticGroupingWithoutChangingManualPrecedence() {
        val modules = sortedMapOf<Model.Coordinate, Model.Module>()
        fun module(gav: String, repository: String = "") = Model.Module(Model.Coordinate.parse(gav)).apply {
            this.repository = Metadata.normalizeScm(repository)
            modules[coordinate] = this
        }

        val android = module("androidx.core:core:1", "https://android.googlesource.com/platform/frameworks/support")
        val anotherAndroid = module("androidx.lifecycle:lifecycle-runtime:2")
        val fork = module("io.ktor:ktor-client:1", "https://github.com/another/ktor")
        val manual = module("io.ktor:ktor-server:1")
        val first = module("org.sample:one:1", "scm:git:git@github.com:Owner/Lib.git")
        val second = module("org.sample:two:2", "https://github.com/owner/lib")
        val differentGroup = module("org.other:one:1", "https://github.com/owner/lib")
        val withoutScm = module("org.unknown:single:1")
        val rule = Generator.Rule(
            "server", "Manual server", null, "https://github.com/owner/server",
            listOf("io.ktor:ktor-server"), emptyList(), emptyList(), emptyList(), emptyList(),
        )

        val projects = Generator.group(modules, listOf(rule), emptyList()).projects.associateBy { it.id }

        assertEquals(setOf(android, anotherAndroid), projects.getValue("builtin:androidx").modules.toSet())
        assertEquals(listOf(fork), projects.getValue("scm:io.ktor|https://github.com/another/ktor").modules)
        val manualProject = projects.getValue("manual:server")
        assertEquals(listOf(manual), manualProject.modules)
        assertEquals("Manual server", manualProject.name)
        assertEquals("https://github.com/owner/server", manualProject.repository)
        assertEquals(setOf(first, second), projects.getValue("scm:org.sample|https://github.com/owner/lib").modules.toSet())
        assertEquals(listOf(differentGroup), projects.getValue("scm:org.other|https://github.com/owner/lib").modules)
        assertEquals(listOf(withoutScm), projects.getValue("module:org.unknown:single").modules)
    }
}
