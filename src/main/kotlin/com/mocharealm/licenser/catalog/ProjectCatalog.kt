package com.mocharealm.licenser.catalog

import com.mocharealm.licenser.metadata.Metadata
import com.mocharealm.licenser.model.Model
import org.tomlj.Toml
import org.tomlj.TomlTable

internal object ProjectCatalog {
    data class Entry(val id: String, val name: String, val repository: String)

    private class Rule(
        val entry: Entry,
        private val include: List<Regex>,
        private val exclude: List<Regex>,
        private val repositories: Set<String>,
    ) {
        fun matches(ga: String, gav: String, repository: String): Boolean =
            (repository.isEmpty() || repository in repositories) &&
                include.any { it.matches(ga) || it.matches(gav) } &&
                exclude.none { it.matches(ga) || it.matches(gav) }
    }

    private val rules: List<Rule> by lazy {
        ProjectCatalog::class.java.getResourceAsStream("/com/mocharealm/licenser/projects.toml")?.use {
            val catalog = Toml.parse(it)
            require(!catalog.hasErrors()) { "Invalid projects.toml: ${catalog.errors().joinToString()}" }
            catalog.keySet().map { id ->
                val table = requireNotNull(catalog.getTable(listOf(id))) { "Expected project table [$id]" }
                readRule(id, table)
            }
        }.orEmpty()
    }

    fun find(coordinate: Model.Coordinate, repository: String): Entry? {
        val ga = coordinate.ga()
        val gav = coordinate.gav()
        return rules.singleOrNull { it.matches(ga, gav, repository) }?.entry
    }

    private fun readRule(id: String, table: TomlTable): Rule {
        val allowed = setOf("name", "repository", "include", "exclude", "repositoryAliases")
        require(table.keySet().all { it in allowed }) { "Unknown key in projects.toml [$id]" }
        val name = table.getString("name").orEmpty()
        val repository = normalizeRepository(id, table.getString("repository"))
        val include = table.strings("include").map(Model::globRegex)
        val exclude = table.strings("exclude").map(Model::globRegex)
        val aliases = table.strings("repositoryAliases").map { normalizeRepository(id, it) }
        require(name.isNotBlank() && include.isNotEmpty()) { "Missing name or include patterns in projects.toml [$id]" }
        return Rule(Entry(id, name, repository), include, exclude, (aliases + repository).toSet())
    }

    private fun normalizeRepository(id: String, value: String?): String =
        Metadata.normalizeScm(value).also {
            require(it.isNotEmpty()) { "Invalid repository URL in projects.toml [$id]: $value" }
        }

    private fun TomlTable.strings(key: String): List<String> {
        val array = getArray(key) ?: return emptyList()
        return (0 until array.size()).map { index ->
            array.getString(index).also { require(it.isNotBlank()) { "Empty $key value in projects.toml" } }
        }
    }
}
