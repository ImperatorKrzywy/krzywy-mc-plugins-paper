plugins {
    base
}

val versions = mapOf(
    "KrzywyEvents" to "1.10.0",
    "KrzywyItems" to "1.3.2",
    "KrzywyLootboxes" to "1.3.6",
    "KrzywyScoreboard" to "1.2.2",
    "KrzywyCoins" to "1.3.4"
)

subprojects {
    apply(plugin = "java")
    group = "pl.krzywy"
    version = versions[name] ?: error("Brak wersji dla $name")

    repositories {
        maven("https://repo.papermc.io/repository/maven-public/") {
            name = "papermc"
        }
    }

    dependencies {
        add("compileOnly", "io.papermc.paper:paper-api:26.3.build.+")
    }

    extensions.configure<org.gradle.api.plugins.JavaPluginExtension> {
        toolchain.languageVersion.set(org.gradle.jvm.toolchain.JavaLanguageVersion.of(25))
        sourceSets.getByName("main") {
            java.setSrcDirs(listOf("src"))
            resources.setSrcDirs(listOf("src"))
            resources.exclude("**/*.java")
        }
    }

    tasks.withType<org.gradle.api.tasks.bundling.Jar>().configureEach {
        archiveBaseName.set(project.name)
        archiveVersion.set(project.version.toString())
        archiveClassifier.set("")
    }
}

project(":KrzywyCoins") {
    dependencies { add("compileOnly", project(":KrzywyItems")) }
}
project(":KrzywyLootboxes") {
    dependencies { add("compileOnly", project(":KrzywyItems")) }
}
