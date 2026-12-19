plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Copied from twinport-sisyphus/core (see CORE-COPY.md). Meant to be extracted into one shared library (ADR 0013).
android {
    namespace = "io.github.twinportgames.core"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig { minSdk = 30 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].java.srcDir("src/main/kotlin")
    sourceSets["test"].java.srcDir("src/test/kotlin")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
}
