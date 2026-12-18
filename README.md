# Twinport Void Stranger

An Android app that plays **Void Stranger** (System Erasure) from **your own copy** of the game, using the [Butterscotch](https://github.com/ButterscotchRunner/Butterscotch) GameMaker runner. Part of the Twinport series of Android ports. It runs on handhelds with a controller and, on dual-screen devices such as the Retroid Pocket Duo, shows a companion screen on the second display.

- Package `io.github.twinportgames.voidstranger`, arm64 only, Android 11 or newer (minSdk 30).
- Licence: **AGPL-3.0** (see `LICENSE` and `NOTICE`). Butterscotch is AGPL-3.0, so this app is too, and the full source of every build is in this repository plus the patch series in `patches/butterscotch/`.
- **No game data is included or published.** The app ships only code. You import the game from your own Steam install.
- No network permission, ads, billing, analytics or updater.

## First run: importing your game

1. Get the Windows Steam install of Void Stranger onto the device: the game's folder (or a zip of it) must be reachable from the Android file picker.
2. Open the app and tap **IMPORT FOLDER** (the folder that contains `data.win`) or **IMPORT ZIP**.
3. The app needs `data.win`, `audiogroup1.dat`, `audiogroup2.dat`, `voidstranger_data.csv` and `options.ini` (this is the pinned target build). Other files next to `data.win` are copied too; Windows programs (`.exe`, `.dll`) and the `steamapps` folder are skipped.
4. **Every file is checked.** The source is hashed while it is read, the copy is flushed and renamed, then read back from disk and hashed again. A size or MD5 mismatch stops the import with a `COPY CORRUPT` message and deletes the bad file. The game cannot be started until all files are proven good, and each launch re-checks the sizes (**VERIFY FILES** re-checks the MD5 of everything).
5. **Where the data goes:** the bulky data (about 310 MB) goes to the app's own folder on the **SD card** when one is present (`getExternalFilesDirs(null)`, second entry, removable, with enough free space), otherwise to internal storage. Saves, logs, notes and settings always stay internal.

Saves live in the app's private storage. **EXPORT SAVES** writes them as one zip to a place you choose; **IMPORT SAVES** restores such a zip (the previous saves are kept as `saves.previous`). Both are in the launcher, and **SAVE EXPORT** is also in the in-game menu (ADR 0006).

## Playing

- **Controller:** the pad is fed to the game as a real gamepad (`gamepad_*`), so Void Stranger shows its own controller prompts and uses its own gamepad bindings. The D-pad (hat axes), sticks and face buttons all work. At the title, hold A until the bar fills.
- **Back button** (and the controller's **Select**) opens the in-app menu: Resume, Settings, Save export, Quit to launcher. Only Quit leaves the game. Select opens the menu instead of reaching the game, because the game itself quits on Select.
- **Settings:** *Touch controls* Auto / On / Off decides whether the touch PAUSE button shows (Auto hides it once you use a controller and shows it again when you touch the screen). *FPS counter* shows the frame rate on the companion screen.

## Companion screen (v0.1)

Drawn in the game's own black-and-white pixel style (ADR 0012), with an original 5x7 pixel font. On a second display it is a `Presentation` (ADR 0003); on a single screen it is a drawer opened with the NOTES tab.

- **Notepad:** draw with a finger; one page per floor; UNDO STROKE and CLEAR.
- **Floor tracker:** shows the floor number only if the game has one. It reads the same floor counter the game's HUD draws (`obj_inventory.ds_player_info[1,2]`) through the runner. It shows nothing else about floors, and nothing at the title or in menus.
- **FPS counter** (toggle) and a touch **PAUSE** button (presses Start). There is no undo or restart button: Void Stranger has its own.

Known limits: the floor tracker mirrors the counter without the HUD's own visibility conditions (unchecked against every area), and the touch controls cover only the PAUSE button, not a full on-screen pad. See `docs` notes in the commit message.

## Building

Needs JDK 17, the Android SDK (platform 36, build-tools 36.0.0, CMake 3.22.1, **NDK 27.2.12479018**) and git.

```
scripts/fetch-butterscotch.sh        # clones Butterscotch at 9aa62ca and applies patches/butterscotch/*.patch into third_party/
scripts/build.sh                     # ./gradlew test assembleDebug, through a space-free symlink
```

`scripts/build.sh` writes `local.properties` and expects the toolchains under `$TWINPORT_TOOLCHAINS` (a folder holding `jdk17/` and `android-sdk-v1/`). Elsewhere, set `JAVA_HOME`, `sdk.dir` in `local.properties`, and run `./gradlew test assembleDebug` from a path without spaces. The first native build is slow (many minutes). The APK is `app/build/outputs/apk/debug/app-debug.apk`.

Layout: `engine/` (Butterscotch native build, JNI class, EGL and render thread, gamepad router), `core/` (shared pieces copied from twinport-sisyphus, see `CORE-COPY.md`), `app/` (launcher, import and verification, saves, game activity, companion screen).

## Debug-build helper

A debuggable build accepts `adb shell am start -n io.github.twinportgames.voidstranger/.LauncherActivity --es import_dir <folder>` to run the same import (copy, verify, storage choice) from a staged folder without the picker. Release builds ignore it.
