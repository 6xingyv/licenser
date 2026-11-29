plugins {
    kotlin("jvm") version "2.2.21"
    application
}

group = "com.mocharealm.licenser"
version = "0.1.0"
repositories { mavenCentral() }
kotlin { jvmToolchain(17) }
application { mainClass.set("com.mocharealm.licenser.importer.ImportSpdx") }
tasks.named<JavaExec>("run") { workingDir = rootDir.parentFile.parentFile }
