# Development notes

Notes for people building or changing the app. End-user documentation is in `README.md`.

## Building

Needs JDK 17, the Android SDK (platform 36, build-tools 36.0.0, CMake 3.22.1, **NDK 27.2.12479018**) and git.

```
scripts/fetch-butterscotch.sh        # clones Butterscotch at 9aa62ca and applies patches/butterscotch/*.patch into third_party/
scripts/build.sh                     # ./gradlew test assembleDebug, through a space-free symlink
```

`scripts/build.sh` writes `local.properties` and expects the toolchains under `$TWINPORT_TOOLCHAINS` (a folder holding `jdk17/` and `android-sdk-v1/`). Elsewhere, set `JAVA_HOME`, `sdk.dir` in `local.properties`, and run `./gradlew test assembleDebug` from a path without spaces. The first native build is slow (many minutes). The APK is `app/build/outputs/apk/debug/app-debug.apk`.

Layout: `engine/` (Butterscotch native build, JNI class, EGL and render thread, gamepad router), `core/` (shared pieces copied from twinport-sisyphus, see `CORE-COPY.md`), `app/` (launcher, import and verification, saves, game activity, companion screen).

## Debug-build helper

A debuggable build accepts `adb shell am start -n io.github.twinportgames.voidstranger/.LauncherActivity --es import_dir <folder>` to run the same import (copy, verify, storage choice) from a staged folder without the picker. `--ez autoplay true` presses Play. Release builds ignore both.

## Device test (Retroid Pocket Duo, 2026-12-19)

Checked on the device: SD-card import of the user's own files (294 MB, size and MD5), launch to the game, controller prompts, the companion on display 2 (floor 8 and 4 locusts matched the HUD), the companion following the game's palette (gray to red), the Back menu, Quit to launcher, the game's own Quit Game, and Play again afterwards. User feedback: "Void Stranger seems to work perfectly fine so far".

Two bugs found and fixed on the way: the game's **Quit Game** did nothing (Butterscotch `script_execute` read a script asset index as a function index; patch 0008), and a controller button release that arrived after the game closed pressed Play in the launcher again.

## Still to check by hand

- **Notebook per floor:** make a page on one floor (+PAGE, draw), walk to another floor, add a page: each page should show its own floor tag. Flip with the arrows (or L1/R1 after touching the notebook).
- **Floor and locusts:** they should appear only while the game's HUD shows them, and disappear at the title and in menus. Collect or spend a locust and watch the number follow the HUD.
- **Palette:** change it in the game (Settings, Graphics, Palette: hold A on the row, then left/right); the companion colours follow within a second.
- **Back button menu:** opens, Resume works, Settings toggles touch controls and FPS, only Quit to launcher leaves.
- **Save export:** Back menu, SAVE EXPORT, pick a folder; then the launcher's IMPORT SAVES restores it.
- **Quit then replay:** Quit to launcher (and the game's own Quit Game), then Play again; the game should start normally.

## Release build

`./gradlew assembleRelease` (or `scripts/build.sh assembleRelease`) builds `app/build/outputs/apk/release/`.

- **Signing** reads `TWINPORT_KEYSTORE`, `TWINPORT_KEY_ALIAS`, `TWINPORT_STORE_PASSWORD` and `TWINPORT_KEY_PASSWORD` from `~/.gradle/gradle.properties` or from environment variables of the same names. It is the one Twinport release key (ADR 0006). With any of them missing, the build still succeeds and produces an **unsigned** APK, and prints a message. Nothing about the key is in this repo. `recomp-building/scripts/make-release-key.sh` in the Twinport core repo creates the key and the properties.
- **`debuggable` is off.** `LauncherActivity` checks `FLAG_DEBUGGABLE` before it honours the `import_dir` and `autoplay` extras, so release builds ignore them.
- **Minify (R8) is off, decided from the source rather than by luck.** `JNI_OnLoad` in `third_party/butterscotch/src/android/main.c` calls `FindClass("net/perfectdreams/butterscotch/android/ButterscotchNative")` and `GetStaticMethodID` for `onTitleChanged` and `onGameSizeChanged` by exact name. R8 renames or strips both unless they are kept, and a failed lookup aborts the library load. Keep rules could fix that, but the APK is mostly native code and assets (the Kotlin dex is small), so minifying saves little and risks a crash that only shows on a device. If it is ever turned on, add `-keep class net.perfectdreams.butterscotch.android.ButterscotchNative { *; }` and test on a device.
- Version: `versionName 0.1.0`, `versionCode 1`. Bump both in `app/build.gradle.kts` for each release.


## Version check

`data/PinnedBuild.kt` holds the size and SHA-1 of the five files of Void Stranger 1.1.3 (the same SHA-1s as `release/recompa.json`; keep the two in step). The importer records each file's SHA-1 in `install.json`; `LauncherActivity.refresh()` shows the warning when they differ and the player has not answered CONTINUE for that import (`Settings.versionWarningAcceptedFor`, keyed by the manifest's `importedAt`). VERIFY FILES hashes every file again and fills in missing SHA-1s for installs made before the check. It only warns: nothing in the app blocks play on a mismatch. Tests: `PinnedBuildTest` in `ImportTest.kt`.

## Engine patches

`patches/butterscotch/` applies on the pinned Butterscotch commit with `git am`. `0010` fixes `object_is_ancestor` (it read `objects[-1]`). The other parent-chain loops in the engine (`runner.c`, `event_table.c`, `vm.c`) are already bounded by the table size and a depth of 32.
