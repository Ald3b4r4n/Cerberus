import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
}

val cerberusVersion = rootProject.extra["cerberusVersion"] as String

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":ui"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.jna)
    implementation(libs.jna.platform)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

// Gera a classe com a versão do app a partir do Gradle.
val generateVersion = tasks.register("generateVersion") {
    val out = layout.buildDirectory.dir("generated/version")
    val v = cerberusVersion
    // -PatualizacaoTeste aponta o atualizador para um servidor local; as versões publicadas usam sempre o GitHub.
    val api = providers.gradleProperty("atualizacaoTeste").getOrElse("https://api.github.com")
    inputs.property("version", v)
    inputs.property("api", api)
    outputs.dir(out)
    doLast {
        val f = out.get().file("cerberus/desktop/BuildInfo.kt").asFile
        f.parentFile.mkdirs()
        f.writeText("package cerberus.desktop\n\nobject BuildInfo {\n    const val VERSION = \"$v\"\n    const val UPDATE_API = \"$api\"\n}\n")
    }
}
sourceSets["main"].kotlin.srcDir(generateVersion)

// Motor YARA-X: DLL oficial do projeto, com versão e SHA-256 fixados. Não fica no repositório.
val yaraXVersion = "1.25.0"
val yaraXSha256 = "62a4072ffea85875f3df15a7c7dca1a115b4bc4db0fd54896e11bd8efa6881c1"
val nativeResources = layout.buildDirectory.dir("nativos")
val fetchYaraX = tasks.register("fetchYaraX") {
    group = "build setup"
    description = "Baixa a DLL oficial do YARA-X e confere o SHA-256"
    val url = "https://github.com/VirusTotal/yara-x/releases/download/v$yaraXVersion/" +
        "yara-x-capi-v$yaraXVersion-x86_64-pc-windows-msvc.zip"
    val zip = rootProject.layout.projectDirectory.file(".cache/nativos/yara-x-capi-$yaraXVersion.zip").asFile
    val sha = yaraXSha256
    val out = nativeResources.map { it.dir("windows-x64") }
    val license = rootProject.layout.projectDirectory.file("licencas/YARA-X-BSD-3.txt").asFile
    inputs.property("sha", sha)
    outputs.dir(out)
    doLast {
        fun digest(f: File) = MessageDigest.getInstance("SHA-256").run {
            f.inputStream().use { s ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    update(buf, 0, n)
                }
            }
            digest().joinToString("") { "%02x".format(it) }
        }
        if (!zip.isFile || digest(zip) != sha) {
            zip.parentFile.mkdirs()
            URI(url).toURL().openStream().use { i -> zip.outputStream().use { i.copyTo(it) } }
        }
        val actual = digest(zip)
        check(actual == sha) { "SHA-256 inesperado para o YARA-X: $actual" }
        val dir = out.get().asFile.apply { mkdirs() }
        ZipFile(zip).use { z ->
            z.getInputStream(z.getEntry("yara_x_capi.dll")).use { i ->
                dir.resolve("yara_x_capi.dll").outputStream().use { i.copyTo(it) }
            }
        }
        license.copyTo(dir.resolve("YARA-X-LICENSE.txt"), overwrite = true)
    }
}

tasks.withType<Test>().configureEach {
    dependsOn(fetchYaraX)
    systemProperty("cerberus.nativos", nativeResources.get().dir("windows-x64").asFile.absolutePath)
    providers.gradleProperty("capturas").orNull?.let { systemProperty("cerberus.capturas", rootProject.file(it).absolutePath) }
    maxHeapSize = "1g"
    testLogging {
        events("failed", "skipped")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

compose.desktop {
    application {
        mainClass = "cerberus.desktop.MainKt"
        jvmArgs += listOf("-Xms64m", "-Xmx768m", "-Dfile.encoding=UTF-8", "-Dsun.stdout.encoding=UTF-8")

        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Cerberus"
            packageVersion = cerberusVersion
            // Só ASCII: o jpackage grava a descrição no .exe sem UTF-8.
            description = "Cerberus"
            vendor = "Ald3b4r4n"
            copyright = "Copyright 2026 Cerberus contributors. GPL-3.0."
            licenseFile.set(rootProject.file("LICENSE"))
            appResourcesRootDir.set(nativeResources)
            modules("java.naming", "java.net.http", "jdk.unsupported", "jdk.crypto.ec")

            windows {
                iconFile.set(rootProject.file("art/cerberus.ico"))
                menuGroup = "Cerberus"
                menu = true
                shortcut = true
                dirChooser = true
                perUserInstall = true
                // Fixo: uma versão nova substitui a instalada em vez de ficar ao lado dela.
                upgradeUuid = "c3b7e0a4-5d19-4f6e-8a2c-91f4d07b6e35"
            }
        }
    }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(fetchYaraX) }

// Ao rodar pelo Gradle, dados e DLLs ficam dentro do projeto.
afterEvaluate {
    tasks.withType<JavaExec>().configureEach {
        dependsOn(fetchYaraX)
        systemProperty("cerberus.dados", rootProject.file(".cache/dados").absolutePath)
        systemProperty("cerberus.nativos", nativeResources.get().dir("windows-x64").asFile.absolutePath)
    }
}
