// O AGP 9 traz Kotlin integrado para o módulo Android; o plugin abaixo atende os módulos
// JVM e multiplataforma e mantém todos no mesmo compilador.
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.multiplatform) apply false
}

// Versão única (PC e Android). Pode ser trocada com -Pcerberus.version=1.2.3
val cerberusVersion: String = providers.gradleProperty("cerberus.version").get()
allprojects {
    extra["cerberusVersion"] = cerberusVersion
}
