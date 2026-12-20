import java.util.Properties

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// The Butterscotch runner (AGPL-3.0): native library plus the thin Kotlin side that owns EGL, the render thread and
// the gamepad feed. Built from third_party/butterscotch (scripts/fetch-butterscotch.sh: pinned commit + patches/butterscotch).
// A different checkout can be named in local.properties as butterscotch.dir.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
val butterscotchDir = file(localProps.getProperty("butterscotch.dir") ?: "${rootProject.projectDir}/third_party/butterscotch")

android {
    namespace = "io.github.twinportgames.voidstranger.engine"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    ndkVersion = "27.2.12479018"
    defaultConfig {
        minSdk = 30
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake {
                arguments += listOf(
                    "-DPLATFORM=android",
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DENABLE_MODERN_GL=ON",
                    "-DENABLE_LEGACY_GL=OFF",
                    "-DAUDIO_BACKEND=miniaudio",
                    "-DVIDEO_BACKEND=none",
                )
                cppFlags += "-std=c++17"
                cFlags += "-std=gnu99"
                // Keep this machine's absolute paths out of __FILE__ strings and debug info in the shipped library.
                for (flag in listOf("-ffile-prefix-map", "-fdebug-prefix-map")) {
                    cFlags += "$flag=${rootProject.projectDir.canonicalPath.replace(" ", "\\ ")}=."
                    cppFlags += "$flag=${rootProject.projectDir.canonicalPath.replace(" ", "\\ ")}=."
                }
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = File(butterscotchDir, "CMakeLists.txt")
            version = "3.22.1"
        }
    }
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
}
