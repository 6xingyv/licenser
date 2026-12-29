package com.mocharealm.licenser

import com.mocharealm.licenser.model.Model
import com.mocharealm.licenser.metadata.Metadata
import com.mocharealm.licenser.generation.Generator
import java.io.File
import java.io.Serializable
import java.nio.file.Files
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*

@CacheableTask
abstract class GenerateTask : DefaultTask() {
    @get:Input abstract val packageName: Property<String>
    @get:Input abstract val className: Property<String>
    @get:Input abstract val strict: Property<Boolean>
    @get:Input abstract val exclusions: ListProperty<String>
    @get:Nested abstract val modules: ListProperty<ModuleInput>
    @get:Nested abstract val rules: ListProperty<RuleInput>
    @get:Nested abstract val poms: ListProperty<PomInput>
    /** Opt-in product resources; legacy Kotlin and NOTICE outputs retain their paths and contents. */
    @get:Input @get:Optional abstract val productResourcesPrefix: Property<String>

    @get:OutputDirectory abstract val kotlinDirectory: DirectoryProperty
    @get:OutputDirectory abstract val noticesDirectory: DirectoryProperty

    data class ModuleInput(
        @get:Input val coordinate: String,
        @get:Input val targets: List<String>,
        @get:Input val direct: List<String>,
        @get:Input val aliases: List<String>,
        @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) val artifacts: List<File>,
    ) : Serializable
    data class PomInput(
        @get:Input val coordinate: String,
        @get:InputFile @get:PathSensitive(PathSensitivity.NONE) val file: File,
    ) : Serializable
    data class RuleInput(
        @get:Input val id: String,
        @get:Input @get:Optional val name: String?,
        @get:Input @get:Optional val version: String?,
        @get:Input @get:Optional val repository: String?,
        @get:Input val includes: List<String>,
        @get:Input val licenses: List<String>,
        @get:Input val copyrights: List<String>,
        @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) val licenseFiles: List<File>,
        @get:InputFiles @get:PathSensitive(PathSensitivity.NONE) val noticeFiles: List<File>,
    ) : Serializable {
        internal constructor(r: ProjectRule) : this(r.id, r.name, r.version, r.repository, r.includes.toList(), r.licenses.toList(), r.copyrights.toList(), listOfNotNull(r.licenseFile), r.notices.toList())
        internal fun rule() = Generator.Rule(id, name, version, repository, includes, licenses, copyrights, licenseFiles, noticeFiles)
    }
    @TaskAction fun generate() {
        val pkg = packageName.get(); val cls = className.get()
        if (!pkg.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*")) || !cls.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) throw GradleException("Invalid Kotlin package/class name")
        val pomFiles = poms.get().associate { it.coordinate to it.file }
        val graph = sortedMapOf<Model.Coordinate, Model.Module>()
        for (input in modules.get()) {
            val m = Model.Module(Model.Coordinate.parse(input.coordinate))
            m.targets.addAll(input.targets); m.direct.addAll(input.direct); m.aliases.addAll(input.aliases)
            try { Metadata.applyPom(m, pomFiles) } catch (_: Exception) { m.diagnostics.add("Invalid Maven POM: ${m.coordinate.gav()}") }
            input.artifacts.forEach { Metadata.scan(m, it) }
            graph[m.coordinate] = m
        }
        val result = Generator.group(graph, rules.get().map { it.rule() }, exclusions.get())
        result.warnings.forEach { logger.warn("ThirdParty: {}", it) }
        if (strict.get() && result.warnings.isNotEmpty()) throw GradleException("ThirdParty: incomplete metadata; see warnings above")
        val root = kotlinDirectory.get().asFile.toPath()
        val destination = root.resolve(pkg.replace('.', '/')).resolve("$cls.kt")
        if (Files.exists(root)) Files.walk(root).use { paths -> paths.filter { Files.isRegularFile(it) && it != destination }.forEach { Files.delete(it) } }
        Model.write(destination, Generator.kotlin(result, pkg, cls))
        val noticesRoot = noticesDirectory.get().asFile.toPath()
        val prefix = productResourcesPrefix.orNull
        if (prefix != null) {
            require(prefix.matches(Regex("[A-Za-z0-9_-]+"))) { "Invalid product resource directory" }
            val product = noticesRoot.resolve(prefix)
            Model.write(product.resolve("catalog.json"), Generator.catalog(result))
            Model.write(product.resolve("THIRD-PARTY-NOTICES.txt"), Generator.notices(result))
        } else {
            Model.write(noticesRoot.resolve("THIRD-PARTY-NOTICES.txt"), Generator.notices(result))
        }
    }
}
