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
- **Back button menu:** opens, Resume works, Settings toggles FPS, only Quit to launcher leaves.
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


## Native-style screens (ADR 0012)

Every screen is one small canvas in the game's own pixel size, drawn pixel by pixel and scaled by a whole number (`core/Native.kt`): the main screen is 224 x 144 (7x on the Duo), the companion 256 x 192 (5x). `NativeView` never takes focus; touches come back in canvas pixels.

- **Game pixels at run time.** `GameArt` reads sprites and fonts from the user's imported `data.win` through the host calls in patch 0012 (`artOpen`, `artSpriteFrameRgba`, `artFontGlyphs`, `artFontImageRgba`). It is a light parse separate from the runner, so the launcher can use it before a game runs. Decoded pixels live in memory only. Nothing from the game is in the repo or the APK.
- **Before the import** (and when the files are damaged) only original pixels are used: `VoidFont` (an original blackletter-flavoured 8-row font, `core/VoidFont.kt`), a dithered frame and a ring emblem. `ScreensTest` draws these on the JVM; set `TWINPORT_PREVIEW_DIR` to also write PPM files for a look.
- **After the import** the launcher is laid out as the game's pause menu (`spr_menu_continue` frame 3, `spr_menu_page_icon_a`, `fnt_text_12`) and the companion shows `spr_title_voidstranger` and the file status.
- **HUD row moved to the companion** (patch 0012, `hudSplit` / `hudTake`): while a second display exists, instances of `obj_floor_*` at y >= 128 are not drawn on the main picture; every 4th frame they draw into a host surface that is read back and shown on the companion. In single-screen drawer mode nothing is split and the HUD stays on top.
- **Notebook pages** are the 224 x 128 playfield (`PageRender`). A SHOT is cut out of the game picture one to one. Pages made before the native style (4:3) are drawn inside the new page at their own aspect and their files are never rewritten.

## The locust toy (ADR 0017)

`LocustToy` is the pure logic (rounds, spawning, catching, best; unit-tested in `LocustToyTest`), `LocustScreen` draws it on the 256 x 192 companion canvas from `spr_locust_idol` (+ `_flash`, `spr_locust_shrink`, `spr_flash`, `spr_sparkle`, `spr_floor`) read from data.win at run time. The launcher shows it when the main page is up, nothing is being imported or reported, and the sprites exist; a status message shows first and a tap on the companion clears it. The best is `Settings.locustBest` (shared preferences, never the saves folder). The launcher ticks it every 33 ms only while visible and aborts the round when it is not.

## Test builds beside the real app

`scripts/build.sh -PtwinportIdSuffix=.nbvs assembleDebug` builds a debuggable copy with another application id, so first-run screens can be tested on a device without touching the real app's data (the installed real app is not debuggable and a debug-signed build cannot replace it). Uninstall the copy afterwards.

## Duo check (2026-12-22 fixes, not yet checked on the Duo)

- Duo check: launcher options column ("FPS COUNTER: OFF", "REMOVE GAME DATA") keeps at least 2 px of margin on the left on every page; the column shifts right when the widest label needs it.
- Duo check: the notebook's "+" button shows a symmetric cross, not a bolt.
- Duo check: in the notebook, WRITE a note, draw a stroke, tap UNDO: each tap removes the last action (note or stroke) in turn.
- Duo check: the three focus modes (`adb shell settings get system screen_focus_lock` is 0 Auto, 1 locked top, 2 locked bottom; change it in the Retroid settings): in each, the pad drives the launcher menu and the game, also after a tap on the companion. Locked bottom: the companion window forwards the pad to the game, and the game does not pause.
- Duo check: `adb shell dumpsys input | grep FocusedDisplayId` reads 0 after taps on the companion, on the lower screen's navigation bar and on the notebook buttons (in the Auto and top-lock modes).
- Duo check: Home clears display 2 (no companion window left); coming back from Recents puts it back.
- Duo check: Play from the launcher shows no Cocoon flash on the lower screen between the launcher's companion and the game's.
- Duo check: the notebook's WRITE tool: tap the page, the keyboard comes up and stays up while typing; it goes away on DONE, on Back, and on a tap outside the page (a button or empty space). A tap on another note moves the editor without the keyboard blinking. The pad keeps driving the game while the keyboard is up.
- Duo check: the companion's first frame (launcher and game, also after Home and back) is centred; the notepad never shows flush left for a moment.
- Duo check: random-dependent behaviour (anything that used the game's own random generator) still plays normally with the 64-bit bitwise operators; nothing crashes, and a failed requirement in `logs/latest.log` names the code entry, object and offset.
- Duo check: after import every launcher page shows the game's real logo (`spr_title_voidstranger`, 108x24, 1x on the 224x144 canvas, crisp): above the tightened seven-item main page, under the shorter IMPORT and SETTINGS lists; the idle companion shows it too. Before import all keep the text title. Rows on the main page stay clear of the logo and of the page diamond, and a tap on each of the 7 rows chooses that row. D-pad and left stick move up and down (wrapping), left and right do nothing (one column), A selects, B goes back, the first item is focused on open and the highlighted row is clearly visible; touch still works.
