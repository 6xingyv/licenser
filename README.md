# Licenser

A Gradle plugin that generates a Kotlin inventory and a third-party notices file from resolved Kotlin Multiplatform dependencies.

## Quick start

Place this repository next to your application and include it in the application's `settings.gradle.kts`.

```kotlin
pluginManagement {
    includeBuild("../licenser")
}
```

Add the plugin to your KMP module's existing `plugins` block.

```kotlin
plugins {
    id("com.mocharealm.licenser")
}
```

Generate the inventory and notices with `./gradlew generateThirdPartyLicenses`. Use `./gradlew.bat` on Windows PowerShell.

- `build/generated/thirdParty/kotlin/generated/thirdparty/ThirdPartyLicenses.kt` is available in `commonMain`. Read the inventory through `generated.thirdparty.ThirdPartyLicenses.projects`.
- `build/generated/thirdParty/notices/THIRD-PARTY-NOTICES.txt` contains license and notice text.

Include the notices file in your final distribution. Check the packaged artifact, especially when Xcode or a separate packaging task assembles it.

## Configuration

Basic usage requires no configuration. The plugin discovers production dependency configurations by default.

```kotlin
thirdParty {
    packageName = "generated.thirdparty"
    className = "ThirdPartyLicenses"
    strict = false // Set to true to fail on warnings.

    // configuration("desktopRuntimeClasspath") // Use an existing configuration.
    exclude("com.example:internal-*")

    projects {
        register("ktor") {
            include("io.ktor:*")
            name = "Ktor"
            repository = "https://github.com/ktorio/ktor"
        }

        register("native-lib") {
            name = "Native Library"
            version = "1.0.0"
            repository = "https://example.com/native-lib"
            license("MIT")
            licenseFile = file("licenses/native-lib/LICENSE")
            copyright("Copyright (c) Native Library contributors")
            noticeFile(file("licenses/native-lib/NOTICE"))
        }
    }
}
```

- `configuration(...)` replaces automatic discovery. Repeat it to select multiple configurations.
- `include(...)` and `exclude(...)` accept `*` and `?` patterns. A rule without `include(...)` adds an external dependency and requires `version`. Maven versions come from Gradle resolution.
- `license(...)` sets the rule's SPDX expressions. Repeat it for multiple expressions. `copyright(...)` and `noticeFile(...)` can also be repeated. Set `licenseFile` once and use paths to existing files.

See the [example project](example/build.gradle.kts).

Licenser preserves supplied legal text and labels catalog fallback text as a reference.

Built-in project metadata lives in [projects.toml](src/main/resources/com/mocharealm/licenser/projects.toml). Explicit project rules take priority. Dependencies outside the catalog are grouped by normalized SCM URL and Maven group ID when SCM metadata is available.

## Development

Run `git submodule update --init` after cloning to fetch the pinned SPDX fixtures.

```sh
./gradlew test auditSpdx
```

`auditSpdx` checks the bundled catalog against the SPDX fixtures in `ref/license-list-XML`. The standalone importer is in [tools/spdx-importer](tools/spdx-importer).
