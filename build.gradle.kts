plugins {
    java
    id("com.gradleup.shadow") version "9.2.2"
}

group = "dev.bindac"
version = "1.1.0"

val pluginVersion = version.toString()

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    // Provided by the server at runtime.
    compileOnly("io.netty:netty-transport:4.1.118.Final")
    implementation("com.github.retrooper:packetevents-spigot:2.13.0")

    testImplementation(platform("org.junit:junit-bom:5.14.1"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // compileOnly does not reach the test classpath, and the config tests exercise
    // PluginConfig.load against a real YamlConfiguration.
    testImplementation("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(21)
}

tasks {
    jar {
        enabled = false
    }
    compileJava {
        options.encoding = "UTF-8"
        options.release = 21
    }
    processResources {
        filteringCharset = "UTF-8"
        inputs.property("version", pluginVersion)
        filesMatching("plugin.yml") {
            expand("version" to pluginVersion)
        }
    }
    test {
        useJUnitPlatform()
        testLogging.events("failed")
    }
    shadowJar {
        archiveClassifier = ""
        relocate("com.github.retrooper.packetevents", "dev.bindac.lib.packetevents")
        relocate("io.github.retrooper.packetevents", "dev.bindac.lib.packeteventsimpl")
        mergeServiceFiles()
    }
    build {
        dependsOn(shadowJar)
    }
}
