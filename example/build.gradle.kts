plugins {
    kotlin("multiplatform") version "2.2.21"
    id("com.mocharealm.licenser")
}
repositories { mavenCentral(); google() }
kotlin {
    jvm()
    js(IR) { nodejs() }
    sourceSets.commonMain.dependencies {
        implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        implementation("io.ktor:ktor-client-core:3.3.1")
    }
}
thirdParty {
    packageName = "app.generated"
    className = "ThirdPartyLicenses"
    projects {
        register("ktor") {
            include("io.ktor:*")
            name = "Ktor"
            repository = "https://github.com/ktorio/ktor"
        }
    }
}
