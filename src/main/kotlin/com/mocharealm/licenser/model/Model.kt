package com.mocharealm.licenser.model

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

internal object Model {
    data class Coordinate(val group: String, val artifact: String, val version: String) : Comparable<Coordinate> {
        fun ga() = "$group:$artifact"
        fun gav() = "${ga()}:$version"
        override fun compareTo(other: Coordinate) = gav().compareTo(other.gav())
        companion object {
            fun parse(gav: String): Coordinate {
                val parts = gav.split(':')
                require(parts.size == 3) { gav }
                return Coordinate(parts[0], parts[1], parts[2])
            }
        }
    }
    data class Legal(val kind: String, val body: String) {
        fun hash() = sha(body)
    }
    class Module(val coordinate: Coordinate) {
        val targets = sortedSetOf<String>()
        val direct = sortedSetOf<String>()
        val aliases = sortedSetOf<String>()
        val licenses = sortedSetOf<String>()
        val declared = sortedSetOf<String>()
        val diagnostics = sortedSetOf<String>()
        val matchedTexts = sortedSetOf<String>()
        val matchedLegalHashes = sortedSetOf<String>()
        val legal = sortedMapOf<String, Legal>()
        var name = ""
        var repository = ""
        var logical = coordinate.ga()
        fun add(kind: String, body: String) {
            val normalized = body.replace("\r\n", "\n").replace('\r', '\n')
            if (normalized.isNotBlank()) {
                val entry = Legal(kind, normalized)
                legal["$kind:${entry.hash()}"] = entry
            }
        }
        fun hasLicense() = legal.values.any { it.kind == "LICENSE" }
    }
    data class Project(val id: String, var name: String, var repository: String, val modules: MutableList<Module> = mutableListOf())
    fun globRegex(glob: String): Regex = glob.map {
        when (it) { '*' -> ".*"; '?' -> "."; else -> Regex.escape(it.toString()) }
    }.joinToString("").toRegex()
    fun matches(glob: String, value: String): Boolean = globRegex(glob).matches(value)
    fun sha(value: String): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))
    fun write(path: Path, value: String) {
        path.parent?.let(Files::createDirectories)
        if (!Files.exists(path) || Files.readString(path) != value) Files.writeString(path, value)
    }
}
