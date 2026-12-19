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
- **Back button** (the Android Back button only) opens the in-app menu: Resume, Settings, Save export, Quit to launcher. Controller buttons, Select included, always go to the game (ADR 0015). Note that Void Stranger itself quits on Select, which now returns you to the launcher.
- **Settings:** *Touch controls* Auto / On / Off decides whether the touch PAUSE button shows (Auto hides it once you use a controller and shows it again when you touch the screen). *FPS counter* shows the frame rate on the companion screen.

## Companion screen (v0.1)

Drawn in the game's own black-and-white pixel style (ADR 0012), with an original 5x7 pixel font. On a second display it is a `Presentation` (ADR 0003); on a single screen it is a drawer opened with the NOTES tab.

- **Notebook:** paged notebook shared with Sisyphus (pen, text, game snapshots, page flipping); a page is tagged with the floor only while the game shows one. Browse mode shows a large page preview with flip arrows and a + button; tapping the preview opens edit mode (WRITE, SHOT, DRAW, UNDO, DONE). The snapshot (SHOT) copies the game surface with `PixelCopy`. Synced from Sisyphus commit 6e7bcf4.
- **Status strip:** floor number and locust count, small, at the top, shown only while one of the game's HUD objects (`obj_floor_hpn` to `obj_floor_hpn4`) exists, so nothing shows at the title, in menus or in cutscenes. Both are read from `obj_inventory.ds_player_info`, the grid the game's HUD object draws from (floor `[1,2]`, locusts `[1,1]`, shown only while the HUD flag `[0,1]` is set, two digits capped at 99). Nothing else is read, and nothing shows at the title or in menus.
- **Palette:** the companion follows the palette chosen in the game (`global.palette_array`, read live through the runner): the darkest colour is the background, the lightest the ink, the third the borders.
- **FPS counter** (toggle) and a touch **PAUSE** button (presses Start). There is no undo or restart button: Void Stranger has its own.

Known limits: the floor and locust readouts follow the HUD's data, not every branch of the HUD's draw code (the HUD draws different layouts near some objects), and the touch controls cover only the PAUSE button, not a full on-screen pad. Old notes keep the ink colour they were saved with when the palette changes.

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

## Test state backups

Test saves and settings were copied off the device with `run-as`, then cleared (imported game files kept), so the game starts fresh. Local only, not in the repo:

- this app: `work/save-backups/io.github.twinportgames.voidstranger/20261219-015104` (`app-state.tar`: saves, settings)
- stock Butterscotch app, Void Stranger save only: `work/save-backups/net.perfectdreams.butterscotch/20261219-015111` (`voidstranger-saves.tar`). Its other library entries were not touched.

## Steps for the user: notebook and HUD strip (nothing to inject, please do by hand)

1. Play, and reach any floor. The strip at the top of display 2 should say FLOOR n (and LOCUSTS nn when the game's HUD shows locusts). Open the game's pause menu or go back to the title: the strip should go blank, as the HUD does.
2. Tap + on the notebook to add a page: it is tagged with the floor. Tap the page preview to edit: WRITE (type a note), SHOT (copies the game screen), DRAW (pen, eraser, colours), DONE. Flip pages with the arrows or by swiping the preview.
3. Walk to another floor and add a page: a different floor tag. Long-press the preview for DELETE PAGE and MOVE EARLIER/LATER.
4. The companion is touch-only (ADR 0015): the controller, L1/R1 and Select all go to the game; the companion window never takes key focus (except while a note is being typed, for the soft keyboard). Check no game button sticks after touching the companion.
5. Another app (`rip.moth.cocoonshell`, an external-display activity) was drawing on display 2 during the last test and covered the companion; close it first if display 2 shows coloured squares.
