<h1>
    Licenser
</h1>

<a href="https://github.com/6xingyv/licenser/stargazers">
    <img src="https://img.shields.io/github/stars/6xingyv/licenser?style=social" alt="Stars">
</a>
<a href="https://github.com/6xingyv/licenser/releases/latest">
    <img src="https://img.shields.io/badge/Releases-Github-white.svg" alt="Github Releases">
</a>
<a href="https://t.me/mocha_pot">
    <img src="https://img.shields.io/badge/Telegram-Community-blue?logo=telegram" alt="Telegram">
</a>

A Gradle plugin that generates Kotlin license inventories and third-party notices for Kotlin Multiplatform projects.

## ✨ Features

- **Automatic Dependency Discovery**: Inspects resolved production Kotlin Multiplatform configurations and groups artifacts by normalized SCM URL and Maven group ID.
- **Code & Notice Generation**: Emits a `commonMain` Kotlin inventory (`ThirdPartyLicenses.kt`), `THIRD-PARTY-NOTICES.txt`, and per-distribution license bundles via `registerDistributionLicenses`.
- **SPDX-Backed Catalog**: Ships built-in project metadata in [projects.toml](./src/main/resources/com/mocharealm/licenser/projects.toml) and preserves supplied legal texts while labeling catalog fallback texts as references.
- **Native & External Entries**: Supports custom project rules (`include`, `exclude`, `license`, `licenseFile`, `copyright`, `noticeFile`) for native libraries and non-Maven components.

## 🚀 Usage

Include this repository in your application's `settings.gradle.kts`:

```kotlin
pluginManagement {
    includeBuild("../licenser")
}
```

Apply the plugin in your KMP module's `build.gradle.kts`:

```kotlin
plugins {
    id("com.mocharealm.licenser")
}
```

Generate the inventory and notices:

```sh
./gradlew generateThirdPartyLicenses
```

- `build/generated/thirdParty/kotlin/generated/thirdparty/ThirdPartyLicenses.kt` — Kotlin inventory accessible via `generated.thirdparty.ThirdPartyLicenses.projects`.
- `build/generated/thirdParty/notices/THIRD-PARTY-NOTICES.txt` — aggregated license and notice text to bundle in your final distribution.

### Configuration

Basic usage works out of the box. Customize discovery or register external/native dependencies via the `thirdParty` extension (see the [example project](./example/build.gradle.kts)):

```kotlin
thirdParty {
    packageName = "generated.thirdparty"
    className = "ThirdPartyLicenses"
    strict = false // Set to true to fail on warnings.

    // configuration("desktopRuntimeClasspath")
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

## 📄 License

SPDX license list data and reference templates are documented in [SPDX-DATA.md](./SPDX-DATA.md). Supplied project license and notice texts are preserved verbatim in generated distributions.

## 🤝 Contributing

Contributions are welcome! Check the [example project](./example/build.gradle.kts) and built-in [projects.toml](./src/main/resources/com/mocharealm/licenser/projects.toml) catalog before submitting changes.

## 🧑‍💻 Dev, Build

Clone the repository and initialize the pinned SPDX fixtures submodule:

```sh
git submodule update --init
./gradlew test auditSpdx
```

`auditSpdx` validates the bundled catalog against the SPDX fixtures in `ref/license-list-XML`. The standalone importer lives in [tools/spdx-importer](./tools/spdx-importer).
