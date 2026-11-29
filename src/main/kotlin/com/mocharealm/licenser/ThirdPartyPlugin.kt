package com.mocharealm.licenser

import com.mocharealm.licenser.gradle.DependencySnapshot
import org.gradle.api.*
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.TaskProvider

class ThirdPartyPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("thirdParty", ThirdPartyExtension::class.java)
        val task = project.tasks.register("generateThirdPartyLicenses", GenerateTask::class.java) {
            group = "build"
            description = "Generates Kotlin third-party license metadata and distribution notices"
            kotlinDirectory.convention(project.layout.buildDirectory.dir("generated/thirdParty/kotlin"))
            noticesDirectory.convention(project.layout.buildDirectory.dir("generated/thirdParty/notices"))
        }
        configureSources(project, task)
        task.configure {
            packageName.set(project.provider { extension.packageName })
            className.set(project.provider { extension.className })
            strict.set(project.provider { extension.strict })
            exclusions.set(project.provider { extension.exclusions.toList() })
            rules.set(project.provider { extension.projects.rules.values.map { GenerateTask.RuleInput(it) } })
            // Defer resolution until Gradle snapshots the task inputs, after variants are finalized.
            val snapshot by lazy { DependencySnapshot.capture(project, extension) }
            modules.set(project.provider { snapshot.modules })
            poms.set(project.provider { snapshot.poms })
        }
    }
    private fun configureSources(project: Project, task: TaskProvider<GenerateTask>) {
        project.pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
            val kotlin = project.extensions.getByName("kotlin")
            @Suppress("UNCHECKED_CAST")
            val sources = reflect(kotlin, "getSourceSets") as NamedDomainObjectCollection<Any>
            sources.named("commonMain").configure {
                val generated = try { reflect(this, "getGeneratedKotlin") } catch (e: GradleException) {
                    if (e.cause !is NoSuchMethodException) throw e
                    reflect(this, "getKotlin")
                }
                (generated as SourceDirectorySet).srcDir(task.flatMap { it.kotlinDirectory })
                (reflect(this, "getResources") as SourceDirectorySet).srcDir(task.flatMap { it.noticesDirectory })
            }
        }
        project.pluginManager.withPlugin("java") {
            if (!project.pluginManager.hasPlugin("org.jetbrains.kotlin.multiplatform")) {
                project.extensions.getByType(JavaPluginExtension::class.java).sourceSets.named("main").configure {
                    resources.srcDir(task.flatMap { it.noticesDirectory })
                }
            }
        }
        for (id in listOf("com.android.application", "com.android.library")) project.pluginManager.withPlugin(id) {
            val android = project.extensions.getByName("android")
            val sources = reflect(android, "getSourceSets")
            val main = reflect(sources, "getByName", arrayOf(String::class.java), "main")
            val assets = reflect(main, "getAssets")
            reflect(assets, "srcDir", arrayOf(Any::class.java), task.flatMap { it.noticesDirectory })
            project.tasks.configureEach { if (name.matches(Regex("(?:merge|generate|package).*Assets"))) dependsOn(task) }
        }
    }
}

internal fun reflect(target: Any, method: String, types: Array<Class<*>> = emptyArray(), vararg values: Any): Any = try {
    val m = target.javaClass.getMethod(method, *types)
    if (!m.canAccess(target)) m.isAccessible = true
    m.invoke(target, *values) ?: Unit
} catch (e: ReflectiveOperationException) {
    throw GradleException("ThirdParty: unsupported API ${target.javaClass.name}.$method", e)
}
internal fun optionalString(target: Any, method: String): String? = try {
    reflect(target, method).takeUnless { it == Unit }?.toString()
} catch (e: GradleException) { if (e.cause is NoSuchMethodException) null else throw e }
