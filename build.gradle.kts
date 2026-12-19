plugins {
    base
}

val versions = mapOf(
    "KrzywyEvents" to "1.2.0",
    "KrzywyItems" to "1.2.4",
    "KrzywyLootboxes" to "1.1.0",
    "KrzywyScoreboard" to "1.2.0",
    "KrzywyCoins" to "1.0.0"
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
