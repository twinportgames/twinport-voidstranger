plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.twinportgames.updater"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig { minSdk = 30 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    // Runtime has no third-party dependencies (HttpURLConnection and the platform's org.json only).
    // The JVM tests need a real org.json, because android.jar's is a stub.
    testImplementation("org.json:json:20231013")
    testImplementation("junit:junit:4.13.2")
}
