import java.net.URI
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val cerberusVersion = rootProject.extra["cerberusVersion"] as String
// 1.2.3 -> 10203
val cerberusVersionCode = cerberusVersion.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
    .let { (it.getOrElse(0) { 0 } * 10000) + (it.getOrElse(1) { 0 } * 100) + it.getOrElse(2) { 0 } }

// Assinatura definitiva: keystore.properties na raiz (fora do Git). Sem ele, o APK sai
// assinado com a chave de depuração e só serve para testes.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) keystorePropsFile.inputStream().use { load(it) }
}

android {
    namespace = "cerberus.android"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.ald3b4r4n.cerberus"
        minSdk = 29
        targetSdk = 37
        versionCode = cerberusVersionCode
        versionName = cerberusVersion
        // O YARA-X só existe para 64 bits, que é o que todo aparelho atual com Android 10 ou mais novo usa.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    androidResources {
        localeFilters += listOf("pt-rBR")
    }

    signingConfigs {
        if (keystorePropsFile.isFile) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            buildConfigField("String", "UPDATE_API", "\"https://api.github.com\"")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            val api = providers.gradleProperty("atualizacaoTeste").getOrElse("https://api.github.com")
            buildConfigField("String", "UPDATE_API", "\"$api\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Comprime o YARA-X dentro do APK: o download cai para menos da metade.
    packaging { jniLibs { useLegacyPackaging = true } }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/**", "org/bouncycastle/pqc/**")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

base {
    archivesName.set("Cerberus-$cerberusVersion")
}

dependencies {
    implementation(project(":core"))
    implementation(project(":ui"))
    implementation(variantOf(libs.jna) { artifactType("aar") })
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.core)
    implementation(libs.kotlinx.coroutines.android)
}

// Motor YARA-X para Android. O projeto oficial não publica essa versão, então ela é compilada do
// código oficial pelo GitHub Actions (.github/workflows/yara-x-android.yml) e conferida por SHA-256.
abstract class FetchYaraXAndroid : DefaultTask() {
    @get:Input abstract val source: Property<String>
    @get:Input abstract val hashes: MapProperty<String, String>
    @get:Internal abstract val cache: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction fun fetch() = hashes.get().forEach { (abi, sha) ->
        val saved = cache.get().file("libyara_x_capi-$abi.so").asFile
        if (!saved.isFile || digest(saved) != sha) {
            saved.parentFile.mkdirs()
            URI("${source.get()}/${saved.name}").toURL().openStream().use { i -> saved.outputStream().use { i.copyTo(it) } }
        }
        val actual = digest(saved)
        check(actual == sha) { "SHA-256 inesperado para ${saved.name}: $actual" }
        saved.copyTo(output.get().file("$abi/libyara_x_capi.so").asFile, overwrite = true)
    }

    private fun digest(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
}

val fetchYaraX = tasks.register<FetchYaraXAndroid>("fetchYaraX") {
    source.set("https://github.com/Ald3b4r4n/Cerberus/releases/download/yara-x-android-1.25.0")
    hashes.set(mapOf(
        "arm64-v8a" to "0867a9fe808a731e1cf59dd7d13617c75fe7d8c1f54963e79b702dbb47d42963",
        "x86_64" to "84e1faaae2b959184a2f9ef8bfc67c6155349fdb41a42da57c43e41431ccc15c",
    ))
    cache.set(rootProject.layout.projectDirectory.dir(".cache/nativos"))
}
androidComponents.onVariants { it.sources.jniLibs?.addGeneratedSourceDirectory(fetchYaraX, FetchYaraXAndroid::output) }
