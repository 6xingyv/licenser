plugins {
    `kotlin-dsl`
    `java-gradle-plugin`
}

group = "com.mocharealm.licenser"
version = "0.1.0"

kotlin { jvmToolchain(17) }
repositories { gradlePluginPortal(); mavenCentral() }

gradlePlugin {
    plugins {
        create("thirdParty") {
            id = "com.mocharealm.licenser"
            implementationClass = "com.mocharealm.licenser.ThirdPartyPlugin"
        }
    }
}

dependencies {
    implementation("org.tomlj:tomlj:1.0.0")
    testImplementation(gradleTestKit())
    testImplementation("junit:junit:4.13.2")
}

// Offline smoke fixtures are compiled as tests, never included in the plugin JAR.
kotlin.sourceSets.named("test") {
    kotlin.srcDir("tests/kotlin")
    kotlin.srcDir("tools/spdx-importer/src/main/kotlin")
}

tasks.register<JavaExec>("auditSpdx") {
    group = "verification"
    description = "Audit all SPDX license templates"

    dependsOn(tasks.testClasses)

    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.mocharealm.licenser.CatalogAudit")

    args(layout.projectDirectory.dir("ref/license-list-XML/test/simpleTestForGenerator").asFile.absolutePath)
}
