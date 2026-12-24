# Twinport Void Stranger

Void Stranger for Android (Twinport) plays **Void Stranger** from **your own copy** of the game. It runs the game with the open-source [Butterscotch](https://github.com/ButterscotchRunner/Butterscotch) GameMaker runner, with native gamepad support, and shows a companion screen (the game's HUD row and a notebook) on dual-screen handhelds such as the Retroid Pocket Duo. It is part of the Twinport series of Android ports.

The app contains no game data. You import the game from your own Steam install, and it never leaves your device. The app has no network access, ads, billing, analytics or updater, and its only permission is `REORDER_TASKS` (it keeps its game window in front of the handheld's launcher).

*Void Stranger is a game by System Erasure. This project is not affiliated with or endorsed by System Erasure or Butterscotch. Please buy the game.*

## Install

[![Add Twinport Void Stranger to Obtainium](docs/badge_obtainium.png)](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522io.github.twinportgames.voidstranger%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252Ftwinportgames%252Ftwinport-voidstranger%2522%252C%2522author%2522%253A%2522twinportgames%2522%252C%2522name%2522%253A%2522Twinport%2520Void%2520Stranger%2522%252C%2522additionalSettings%2522%253A%2522%257B%255C%2522apkFilterRegEx%255C%2522%253A%255C%2522%255Etwinport%255C%255C%255C%255C-voidstranger-%255B0-9%255D%255B0-9.%255D%252A%255C%255C%255C%255C.apk%2524%255C%2522%257D%2522%257D)

Or download `twinport-voidstranger-0.2.0.apk` from the [releases page](https://github.com/twinportgames/twinport-voidstranger/releases) and install it. Releases are signed with one Twinport key, so each one installs over the last and keeps your saves. There is no in-app updater yet: use Obtainium, or install the new APK over the old one.

Requirements: an arm64 Android device, Android 11 or newer. Tested on the Retroid Pocket Duo.

## You need your own Steam copy

The app contains no game data. You need your own copy of Void Stranger on Steam: Steam app 2121980, Windows build 1.1.3 (depot 2121981).

1. Get the game's folder from your PC (the one that holds `data.win`) onto the device, as a folder or a zip. Put it somewhere the Android file picker can open, such as `Download` or a new folder on the SD card.
2. Open the app and tap **IMPORT FOLDER** (pick the folder that contains `data.win`) or **IMPORT ZIP**.
3. The app copies `data.win`, `audiogroup1.dat`, `audiogroup2.dat`, `voidstranger_data.csv` and `options.ini` (about 310 MB). Windows programs and the `steamapps` folder are never copied.
4. Every file is hashed while it is read and again from disk; if anything is wrong the import stops. **VERIFY FILES** in the launcher re-checks later.
5. Tap **PLAY**.

About 310 MB of free space is needed for the game data (it goes to the SD card when there is one). Saves, settings and notes live in the app's private storage: **EXPORT SAVES** in the launcher writes them to a zip, **IMPORT SAVES** restores one.

**Version check.** After the import the app compares the size and SHA-1 of the five files with Void Stranger 1.1.3. If they differ it warns you: *"These files don't match Void Stranger 1.1.3, the version this app was tested with. It may not work correctly."* **CONTINUE** keeps the files and plays anyway (the app remembers your answer for that import). **CANCEL** removes the imported files so you can import another copy. The app never stops you from playing; **VERIFY FILES** runs the same check.

At the title screen, hold A until the bar fills.

![The game's opening settings prompt, the first screen after PLAY](docs/screenshots/01-launcher.png)

## Controls

- **Gamepad:** the pad is passed to the game as a real gamepad, so Void Stranger shows its **own controller prompts** (the game's button icons for a gamepad rather than keyboard keys) and uses its own bindings. D-pad (including hat-axis D-pads), sticks and face buttons all work.
- **Android Back button:** opens the app menu (Resume, Settings, Save export, To launcher). Controller buttons always go to the game, Select included. Void Stranger's own Quit returns you to the launcher.
- **Touch:** there is no on-screen pad or pause button; the companion screen is for notes only. Pause with the game's own controls.

## The locust toy

While the launcher's main page is up, the companion screen is a small toy (ADR 0017): rounds of 30 seconds in which you tap or swipe the locusts hopping along a row of the game's floor tiles. Tap to start, tap to play again. It shows your count, the countdown and your best, which is kept in the app's own data only: not in the game's save and not in save export. It never reads or writes your save and never touches your real locust count. Pressing PLAY ends a round with no result. Its sprites come from your own game files at run time.

## The companion screen

The companion screen is a second view of the game, built for handhelds with two displays such as the Retroid Pocket Duo. It is **touch-only by design**: the controller always drives the game, and nothing on the companion screen takes the controller's focus. Following the series rules, it only ever shows what the game itself would show.

![The game on the main display (left) and the companion on the second display (right), showing the floor strip](docs/screenshots/03-side-by-side.png)

What it shows, in the game's own black-and-white pixel style with the game's own font and art read from your imported files at run time (before the import, an original pixel font drawn for this port is used):

- **It follows the game's palette.** Change the palette in the game (Settings, Graphics, Palette) and the companion changes colour with it.
- **The game's HUD row, moved** to the top of the companion (VOID, locusts, floor). On two displays it is hidden from the main picture and shown only here; on a single screen it stays where the game draws it. It appears only while the game's own HUD shows it. At the title, in menus and in cutscenes it is blank, so it never spoils anything.
- **A notebook** for your own notes, in two modes:
  - *Browse:* a page the size of the game's playfield (a snapshot is one to one) with flip arrows, a **+** button to add a page, and swipe to flip. A page is tagged with the floor you were on when you made it.
  - *Edit* (tap the preview): **WRITE** for typed notes, **SHOT** to paste a snapshot of the game screen, **DRAW** with a pen, eraser and colours, **UNDO**, and **DONE**. Tap the page number in browse mode to move a page earlier or later or to delete it.
- **FPS counter** (optional, switched in SETTINGS): a bar at the bottom in the style of the HUD row. With it off, the notebook sits a little lower and the bar is gone.

![The notebook on floor B001: browse mode (left) and edit mode (right), with a snapshot of the game and a pen circle around the stairs](docs/screenshots/04-notebook.png)

**On a single screen** there is no second display, so the companion becomes a drawer: a **NOTES** tab sits at the edge of the game, and sliding it open gives you the same companion over the game. The game keeps running underneath, and the controller still plays the game.

## Settings and the menu

The launcher is laid out like the game's own pause menu and works with the D-pad and A, or by touch. Settings (in the launcher and the Back menu): the **FPS counter** on/off. The launcher's SETTINGS page also has **REMOVE GAME DATA** (saves are kept); **IMPORT** offers folder or zip again; **LICENSES** is its own page.

## Saves

Saves, settings and notes live in the app's private storage, so uninstalling the app deletes them. **EXPORT SAVES** (in the launcher, or **SAVE EXPORT** in the in-game menu) writes them to a zip in a folder you choose. **IMPORT SAVES** restores such a zip; the previous saves are kept as `saves.previous`.

## Known limits

- The floor and locust readouts follow the HUD's data, not every case of the HUD's drawing.
- Only Void Stranger 1.1.3 was tested. Other versions import with a warning and may not work.

## Licences in the app

The launcher's **LICENSES** button shows the licence texts of the third-party code inside the app (miniz, Box2D, miniaudio, stb, Wuffs, bzip2, Kotlin and AndroidX, among others). The same text is in `app/src/main/assets/licenses.txt`.

## Screenshots and the game's art

The screenshots show Void Stranger running, all from the very start of the game (the opening prompt and the first floor, B001). The game's art, music and everything else in it belong to System Erasure and its creators. **This app ships none of it**: it contains no game files and no game art, and the game data on your device is only what you imported from your own copy.

## Runner note

The runner's bitwise operators now work on 64-bit integers as GameMaker's do (patches 0013 and 0014, a native test in `tests/native/run_bitwise_test.sh` inside the Butterscotch checkout). Behaviour that depends on random numbers, or on any other bitwise arithmetic, may change slightly: it now matches the PC game.

## AI disclosure

This project's code, documentation and companion designs were written largely with AI coding assistants (Anthropic's Claude), directed, tested on real hardware and approved by a human maintainer. No game assets are included or generated; game content is read from your own copy at run time.

## Credits

- **Void Stranger** by System Erasure (not included).
- **Butterscotch** by the Butterscotch authors, the GameMaker runner this app is built on (AGPL-3.0). Our patches to it are in `patches/butterscotch/`.
- The "Get it on Obtainium" badge (`docs/badge_obtainium.png`) is from [Obtainium](https://github.com/ImranR98/Obtainium) by ImranR98 and contributors, GPL-3.0, unmodified. This project is not affiliated with Obtainium.
- Twinport: the app, the launcher, the import and save tools, the companion screen and the pixel font (original work).

## Licence and source

The app is licensed under the **GNU Affero General Public License, version 3** (see `LICENSE`), because Butterscotch is. The complete corresponding source is this repository plus the Butterscotch commit named in `NOTICE`; `scripts/fetch-butterscotch.sh` fetches that commit and applies `patches/butterscotch/`. See `NOTICE` for the third-party components; their licence texts are in the app under **LICENSES** in the launcher.

Building from source and development notes: `docs/DEVELOPMENT.md`. Release steps for maintainers: `RELEASING.md`.
