import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.jna)
}

application { mainClass.set("cerberus.base.MainKt") }

tasks.named<JavaExec>("run") {
    // O gerador roda no Windows, com o mesmo YARA-X do app e arquivos limpos de verdade.
    dependsOn(":desktop:fetchYaraX")
    workingDir = rootDir
    maxHeapSize = "1g"
    systemProperty("cerberus.nativos", rootProject.file("desktop/build/nativos/windows-x64").absolutePath)
}
