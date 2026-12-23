plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing (ADR 0006): one Twinport key for every app. Each value comes from ~/.gradle/gradle.properties or from an
// environment variable of the same name; nothing about the key lives in this repo. scripts: recomp-building/scripts/make-release-key.sh.
fun twinportSigningValue(name: String): String? =
    (providers.gradleProperty(name).orNull ?: providers.environmentVariable(name).orNull)?.takeIf { it.isNotBlank() }
val twinportKeystore = twinportSigningValue("TWINPORT_KEYSTORE")
val twinportKeyAlias = twinportSigningValue("TWINPORT_KEY_ALIAS")
val twinportStorePassword = twinportSigningValue("TWINPORT_STORE_PASSWORD")
val twinportKeyPassword = twinportSigningValue("TWINPORT_KEY_PASSWORD")
val twinportCanSign = listOf(twinportKeystore, twinportKeyAlias, twinportStorePassword, twinportKeyPassword).all { it != null } &&
    file(twinportKeystore!!).isFile

android {
    namespace = "io.github.twinportgames.voidstranger"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        // -PtwinportIdSuffix=.test installs a second copy beside the real app (device tests of first-run screens never touch the real data)
        applicationId = "io.github.twinportgames.voidstranger" + ((project.findProperty("twinportIdSuffix") as String?) ?: "")
        minSdk = 30
        targetSdk = 36
        versionCode = 8
        versionName = "0.2.0-rc6"
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        if (twinportCanSign) {
            create("release") {
                storeFile = file(twinportKeystore!!)
                keyAlias = twinportKeyAlias
                storePassword = twinportStorePassword
                keyPassword = twinportKeyPassword
            }
        }
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = false // R8 would strip or rename the JNI class and its natives; see docs/DEVELOPMENT.md
            // Without the signing properties the release APK is left unsigned (the build still succeeds).
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    sourceSets["main"].java.srcDir("src/main/kotlin")
    sourceSets["test"].java.srcDir("src/test/kotlin")
    testOptions { unitTests.isReturnDefaultValues = true; unitTests.isIncludeAndroidResources = true } // resources: Robolectric (CompanionFirstFrameTest)
}

dependencies {
    implementation(project(":engine"))
    implementation(project(":core"))
    implementation(project(":twinport-companion-focus"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
    testImplementation("org.robolectric:robolectric:4.14.1") // real View measure, layout and draw on the JVM (the companion's first frame)
}

if (!twinportCanSign) {
    gradle.taskGraph.whenReady {
        if (allTasks.any { it.path.startsWith(":app:") && (it.name == "assembleRelease" || it.name == "packageRelease") }) {
            logger.warn(
                "\nTwinport: release signing is not configured, so the release APK will be UNSIGNED and cannot be installed.\n" +
                    "  Set TWINPORT_KEYSTORE, TWINPORT_KEY_ALIAS, TWINPORT_STORE_PASSWORD and TWINPORT_KEY_PASSWORD in ~/.gradle/gradle.properties\n" +
                    "  (or as environment variables), or run recomp-building/scripts/make-release-key.sh first.\n",
            )
        }
    }
}
