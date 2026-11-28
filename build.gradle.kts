plugins {
    kotlin("jvm") version "2.1.21"
    kotlin("plugin.serialization") version "2.1.21"
    id("org.jetbrains.intellij.platform") version "2.6.0"
}

group = "io.github.jvpgjava"
version = "0.1.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")

    testImplementation(platform("org.junit:junit-bom:5.12.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("junit:junit:4.13.2")

    intellijPlatform {
        intellijIdeaCommunity("2025.1")
    }
}

kotlin {
    jvmToolchain(21)
}

intellijPlatform {
    pluginConfiguration {
        id = "io.github.jvpgjava.creatingj"
        name = "CreatingJ Code"
        version = project.version.toString()
        description = "Agente de programação da plataforma CreatingJ nas IDEs JetBrains — Não existe limite para sua imaginação."
        vendor {
            name = "João Vitor Prestes Grando"
            url = "https://github.com/jvpgjava/creatingj-jetbrains"
        }
        ideaVersion {
            sinceBuild = "243"
        }
    }
    buildSearchableOptions = false
}

tasks {
    test {
        useJUnitPlatform()
    }
}
