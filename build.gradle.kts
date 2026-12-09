plugins {
    kotlin("jvm") version "2.4.20"
}

group = "ru.voidrp"
version = "0.5.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.4.build.57-alpha")
    // Kotlin stdlib загружается Paper автоматически через plugin.yml `libraries`.
    compileOnly(kotlin("stdlib"))
    // Gson уже встроен в Paper.
    compileOnly("com.google.code.gson:gson:2.11.0")
}

kotlin {
    jvmToolchain(25)
}

tasks.processResources {
    val tokens = mapOf("version" to project.version.toString())
    inputs.properties(tokens)
    filesMatching("plugin.yml") { expand(tokens) }
}
