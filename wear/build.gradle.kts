import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.10"
}

android {
    namespace = "org.fossify.messages.wear"
    compileSdk = project.libs.versions.app.build.compileSDKVersion.get().toInt()

    defaultConfig {
        applicationId = "org.fossify.messages.wear"
        minSdk = 30 // Wear OS 3+
        targetSdk = project.libs.versions.app.build.targetSDK.get().toInt()
        versionCode = 1
        versionName = "0.1"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        val javaVersion = JavaVersion.valueOf(libs.versions.app.build.javaVersion.get())
        sourceCompatibility = javaVersion
        targetCompatibility = javaVersion
    }

    tasks.withType<KotlinCompile> {
        compilerOptions.jvmTarget.set(
            JvmTarget.fromTarget(project.libs.versions.app.build.kotlinJVMTarget.get())
        )
    }
}

dependencies {
    // Shared sync protocol (servant engine, frames, codec) — same library the web client uses.
    implementation("org.fossify.sync:protocol")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Ed25519 / X25519 / ChaCha20-Poly1305 KEY GENERATION across all Wear OS images. Older platform
    // providers lack Ed25519 key-gen, and Conscrypt only does Ed25519 signatures — BouncyCastle
    // implements the full set under the exact JCA names SyncCrypto uses.
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    implementation(libs.kotlinx.serialization.json)

    // Local cache
    implementation(libs.bundles.room)
    ksp(libs.androidx.room.compiler)

    // AndroidX core + lifecycle
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")

    // Compose (BOM-aligned) + Wear Compose Material 3
    val composeBom = platform("androidx.compose:compose-bom:2026.03.01")
    implementation(composeBom)
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")

    implementation("androidx.wear.compose:compose-material3:1.5.0")
    implementation("androidx.wear.compose:compose-foundation:1.5.0")
    implementation("androidx.wear.compose:compose-navigation:1.5.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
