package com.mocharealm.licenser

import java.io.File
import org.gradle.api.Action

open class ThirdPartyExtension {
    var packageName: String = "generated.thirdparty"
    var className: String = "ThirdPartyLicenses"
    var strict: Boolean = false
    val projects = ProjectRules()
    internal val exclusions = mutableListOf<String>()
    internal val configurations = mutableListOf<String>()
    fun projects(action: Action<in ProjectRules>) = action.execute(projects)
    fun exclude(pattern: String) { exclusions.add(pattern) }
    fun configuration(name: String) { configurations.add(name) }
}

open class ProjectRules {
    internal val rules = linkedMapOf<String, ProjectRule>()
    fun register(id: String, action: Action<in ProjectRule>) {
        require(id.isNotBlank() && id !in rules) { "Duplicate/empty project ID: $id" }
        val rule = ProjectRule(id)
        action.execute(rule)
        rules[id] = rule
    }
}

open class ProjectRule(internal val id: String) {
    var name: String? = null
    var version: String? = null
    var repository: String? = null
    var licenseFile: File? = null
    internal val includes = mutableListOf<String>()
    internal val licenses = mutableListOf<String>()
    internal val copyrights = mutableListOf<String>()
    internal val notices = mutableListOf<File>()
    fun include(pattern: String) { includes.add(pattern) }
    fun license(spdx: String) { licenses.add(spdx) }
    fun copyright(text: String) { copyrights.add(text) }
    fun noticeFile(file: File) { notices.add(file) }
}
