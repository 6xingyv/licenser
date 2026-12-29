package com.mocharealm.licenser

import com.mocharealm.licenser.gradle.DependencySnapshot
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.tasks.TaskProvider

/**
 * Optional, separately packaged inventory for one application's real runtime graph.
 * Resolves once when Gradle snapshots task inputs, never during project configuration.
 * Wires no common source set and does not alter the default KMP union task.
 */
fun Project.registerDistributionLicenses(
    taskName: String,
    runtime: Configuration,
    distributionLabel: String,
    productResourcesPrefix: String,
    configure: (ThirdPartyExtension, Configuration) -> Unit = { _, _ -> },
): TaskProvider<GenerateTask> {
    require(runtime.isCanBeResolved) { "${runtime.name} must be resolvable" }
    require(distributionLabel.matches(Regex("[A-Za-z0-9_-]+"))) { "Invalid distribution label" }
    val owner = this
    val configuration by lazy {
        ThirdPartyExtension().also { configure(it, runtime) }
    }
    val snapshot by lazy {
        DependencySnapshot.capture(owner, configuration, distributionLabel to runtime)
    }
    return tasks.register(taskName, GenerateTask::class.java) {
        group = "build"
        description = "Generate third-party resources for $distributionLabel"
        kotlinDirectory.convention(owner.layout.buildDirectory.dir("generated/distributionLicenses/$taskName/$distributionLabel/kotlin"))
        noticesDirectory.convention(owner.layout.buildDirectory.dir("generated/distributionLicenses/$taskName/$distributionLabel/resources"))
        this.productResourcesPrefix.set(productResourcesPrefix)
        packageName.set(owner.provider { configuration.packageName })
        className.set(owner.provider { configuration.className })
        strict.set(owner.provider { configuration.strict })
        exclusions.set(owner.provider { configuration.exclusions.toList() })
        rules.set(owner.provider { configuration.projects.rules.values.map { GenerateTask.RuleInput(it) } })
        modules.set(owner.provider { snapshot.modules })
        poms.set(owner.provider { snapshot.poms })
    }
}
