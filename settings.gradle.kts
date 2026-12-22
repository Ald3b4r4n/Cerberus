import java.util.Properties

pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

// Trava de disco: com "cerberus.discoProibido=C" no local.properties, a build para antes de
// gravar qualquer coisa se o projeto, o cache do Gradle ou a pasta temporária estiverem lá.
val localProps = Properties().apply {
    val f = rootDir.resolve("local.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}
localProps.getProperty("cerberus.discoProibido")?.trim()?.takeIf { it.isNotEmpty() }?.let { drive ->
    val watched = mapOf(
        "pasta do projeto" to rootDir,
        "GRADLE_USER_HOME" to gradle.gradleUserHomeDir,
        "pasta temporária (TEMP)" to File(System.getProperty("java.io.tmpdir")),
    )
    val offenders = watched.filterValues { it.absolutePath.startsWith("$drive:", ignoreCase = true) }
    if (offenders.isNotEmpty()) {
        val list = offenders.entries.joinToString("\n") { "  - ${it.key}: ${it.value}" }
        throw GradleException(
            "Build interrompida: o disco $drive: está proibido neste computador.\n$list\n" +
                "Use scripts\\build.ps1 ou crie o local.env.bat (veja o README).",
        )
    }
}

rootProject.name = "Cerberus"
include(":core", ":ui", ":desktop", ":android", ":base")
