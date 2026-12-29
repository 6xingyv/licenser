package com.mocharealm.licenser.gradle

import com.mocharealm.licenser.model.Model
import com.mocharealm.licenser.metadata.Metadata
import com.mocharealm.licenser.generation.Generator
import com.mocharealm.licenser.GenerateTask
import com.mocharealm.licenser.ThirdPartyExtension
import com.mocharealm.licenser.reflect
import com.mocharealm.licenser.optionalString
import java.io.File
import java.util.ArrayDeque
import java.util.Locale
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.component.ComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ModuleComponentSelector
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact

/** Collects serializable task inputs from the finalized production configurations. */
internal object DependencySnapshot {
    private data class Scope(val label: String, val configuration: Configuration)
    private fun coordinate(id: ModuleComponentIdentifier) = Model.Coordinate(id.group, id.module, id.version)
    private class Collected(val identifier: ModuleComponentIdentifier) {
        val coordinate = coordinate(identifier)
        val targets = sortedSetOf<String>()
        val direct = sortedSetOf<String>()
        val aliases = sortedSetOf<String>()
        val artifacts = mutableSetOf<File>()
    }
    private fun scopes(project: Project, ext: ThirdPartyExtension): List<Scope> {
        val result = sortedMapOf<String, Scope>()
        fun add(label: String, conf: Configuration) {
            if (!conf.isCanBeResolved) throw GradleException("Not resolvable: ${conf.name}")
            result["$label|${conf.name}"] = Scope(label, conf)
        }
        if (ext.configurations.isNotEmpty()) {
            ext.configurations.forEach { add(it, project.configurations.getByName(it)) }
            return result.values.toList()
        }
        val kotlin = project.extensions.findByName("kotlin")
        if (project.pluginManager.hasPlugin("org.jetbrains.kotlin.multiplatform") && kotlin != null) {
            for (target in (reflect(kotlin, "getTargets") as Iterable<*>).filterNotNull()) {
                val name = reflect(target, "getName").toString()
                val platform = reflect(target, "getPlatformType").toString()
                if (platform.equals("common", true) || name == "metadata") continue
                for (compilation in (reflect(target, "getCompilations") as Iterable<*>).filterNotNull()) {
                    val cn = reflect(compilation, "getName").toString(); val low = cn.lowercase(Locale.ROOT)
                    if (cn != "main" && !(platform.equals("androidJvm", true) && "test" !in low && "benchmark" !in low)) continue
                    val runtime = optionalString(compilation, "getRuntimeDependencyConfigurationName")
                    val compile = optionalString(compilation, "getCompileDependencyConfigurationName")
                    val conf = runtime?.let(project.configurations::findByName)?.takeIf { it.isCanBeResolved }
                        ?: compile?.let(project.configurations::findByName)?.takeIf { it.isCanBeResolved }
                    if (conf != null) add(if (cn == "main") name else "$name:$cn", conf)
                }
            }
        } else project.configurations.findByName("runtimeClasspath")?.takeIf { it.isCanBeResolved }?.let { add("jvm", it) }
        return result.values.toList()
    }
    private fun visit(root: ResolvedComponentResult, target: String, all: MutableMap<Model.Coordinate, Collected>) {
        val visited = mutableSetOf<ComponentIdentifier>()
        val queue = ArrayDeque<ResolvedComponentResult>().apply { add(root) }
        while (queue.isNotEmpty()) {
            val current = queue.remove()
            if (!visited.add(current.id)) continue
            for (edge in current.dependencies) {
                if (edge.isConstraint) continue
                if (edge is UnresolvedDependencyResult) throw GradleException("ThirdParty: unresolved dependency ${edge.attempted.displayName}", edge.failure)
                if (edge !is ResolvedDependencyResult) continue
                val selected = edge.selected; queue.add(selected)
                val id = selected.id as? ModuleComponentIdentifier ?: continue
                val c = all.getOrPut(coordinate(id)) { Collected(id) }
                c.targets.add(target); if (current === root) c.direct.add(target)
                val requested = edge.requested as? ModuleComponentSelector
                if (requested != null && requested.group == id.group) c.aliases.add("${requested.group}:${requested.module}")
            }
        }
    }
    data class Snapshot(val modules: List<GenerateTask.ModuleInput>, val poms: List<GenerateTask.PomInput>)

    fun capture(
        project: Project,
        ext: ThirdPartyExtension,
        distribution: Pair<String, Configuration>? = null,
    ): Snapshot {
        val all = sortedMapOf<Model.Coordinate, Collected>()
        val scopes = distribution?.let { listOf(Scope(it.first, it.second)) } ?: scopes(project, ext)
        if (scopes.isEmpty() && ext.projects.rules.isEmpty()) throw GradleException("ThirdParty: no production configurations found; use thirdParty.configuration(name)")
        scopes.forEach { visit(it.configuration.incoming.resolutionResult.rootComponent.get(), it.label, all) }
        all.values.removeIf { c -> ext.exclusions.any { Generator.matchesModule(it, c.coordinate, c.aliases) } }
        for (scope in scopes) {
            val artifacts = scope.configuration.incoming.artifactView {
                componentFilter { id -> id is ModuleComponentIdentifier && coordinate(id) in all }
                setLenient(false)
            }.artifacts.artifacts
            artifacts.forEach { a -> (a.id.componentIdentifier as? ModuleComponentIdentifier)?.let { all[coordinate(it)]?.artifacts?.add(a.file) } }
        }
        val poms = resolvePoms(project, all.values)
        return Snapshot(
            all.values.map { c -> GenerateTask.ModuleInput(c.coordinate.gav(), c.targets.toList(), c.direct.toList(), c.aliases.toList(), c.artifacts.sortedWith(compareBy<File> { it.name }.thenBy { it.absolutePath })) },
            poms.map { (id, file) -> GenerateTask.PomInput(id, file) },
        )
    }
    private fun resolvePoms(project: Project, all: Collection<Collected>): Map<String, File> {
        val poms = sortedMapOf<String, File>()
        if (all.isNotEmpty()) {
            val query = project.dependencies.createArtifactResolutionQuery().forComponents(all.map { it.identifier }).withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java).execute()
            for (component in query.resolvedComponents) {
                val id = component.id as? ModuleComponentIdentifier ?: continue
                component.getArtifacts(MavenPomArtifact::class.java).filterIsInstance<ResolvedArtifactResult>().forEach { poms[coordinate(id).gav()] = it.file }
            }
        }
        val tried = poms.keys.toMutableSet()
        var level = poms.values.toList()
        repeat(32) {
            if (level.isEmpty()) return poms
            val next = mutableListOf<File>()
            for (file in level) try {
                val pom = Metadata.pom(file)
                if (pom.repository.isNotBlank() && pom.licenses.isNotEmpty() && "\${" !in pom.repository && pom.licenses.none { "\${" in it.first || "\${" in it.second }) continue
                val parent = pom.parent ?: continue
                if (parent.group.isBlank() || parent.artifact.isBlank() || parent.version.isBlank() || "\${" in parent.gav() || !tried.add(parent.gav())) continue
                val detached = project.configurations.detachedConfiguration(project.dependencies.create("${parent.gav()}@pom"))
                detached.isTransitive = false
                val resolved = detached.incoming.artifactView { setLenient(true) }.files.files.singleOrNull() ?: continue
                poms[parent.gav()] = resolved; next.add(resolved)
            } catch (_: Exception) { project.logger.info("ThirdParty: could not inspect parent POM for {}", file.name) }
            level = next
        }
        return poms
    }
}
