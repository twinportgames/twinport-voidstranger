# Void Stranger for Android (Twinport)

An Android app that plays **Void Stranger** from **your own copy** of the game. It runs the game with the open-source [Butterscotch](https://github.com/ButterscotchRunner/Butterscotch) GameMaker runner, with native gamepad support, and shows a companion screen (floor, notebook) on dual-screen handhelds such as the Retroid Pocket Duo. It is part of the Twinport series of Android ports.

The app contains no game data. You import the game from your own Steam install, and it never leaves your device. The app has no network access, ads, billing, analytics or updater.

*Void Stranger is a game by System Erasure. This project is not affiliated with or endorsed by them. Please buy the game.*

## What you need

- **Your own copy of Void Stranger on Steam**, the Windows build, **version 1.1.3** (Steam app 2121980, depot 2121981, manifest 6229122826867526209). The app is built for exactly this version.
- An **arm64 Android device**, Android 11 or newer.
- Free space: about 310 MB for the game data (it goes to the SD card when there is one), plus the app.
- A gamepad is recommended. The game was tested on a Retroid Pocket Duo.

## Installing and importing the game

1. Install the APK from the releases page.
2. Get the game's folder from your PC onto the device (copy it, or zip it). The folder that holds `data.win` must be reachable from the Android file picker.
3. Open the app and tap **IMPORT FOLDER** (pick the folder that contains `data.win`) or **IMPORT ZIP**.
4. The app needs these five files: `data.win`, `audiogroup1.dat`, `audiogroup2.dat`, `voidstranger_data.csv` and `options.ini`. Other files next to `data.win` are copied too, except Windows programs (`.exe`, `.dll`) and the `steamapps` folder.
5. Every copied file is verified: the copy is read back and checked against the source. If anything is wrong the import stops with a `COPY CORRUPT` message and removes the bad file. **VERIFY FILES** in the launcher checks everything again later.
6. Tap **PLAY**. At the title screen, hold A until the bar fills.

## Controls

- **Gamepad:** the pad is passed to the game as a real gamepad, so Void Stranger shows its own controller prompts and uses its own bindings.
- **Android Back button:** opens the app menu (Resume, Settings, Save export, Quit to launcher). Controller buttons always go to the game. Void Stranger's own Quit on Select returns you to the launcher.
- **Touch controls** (Settings): Auto, On or Off. A PAUSE button appears on screen; in Auto it hides itself once you use a controller.

## The companion screen

On a device with a second display, the companion screen shows there; on a single screen it is a drawer opened from the NOTES tab. It is touch-only, so the controller always drives the game. It is drawn in the game's black-and-white pixel style and follows the palette you choose in the game.

- **Floor and locust count**, shown only while the game's own HUD shows them. Nothing the game would not show is ever shown.
- **Notebook:** paged notes with typing, drawing, and screenshots of the game. Pages are tagged with the floor.
- **FPS counter** and a **PAUSE** button (Start).

## Saves

Saves, settings and notes live in the app's private storage, so uninstalling the app deletes them. **EXPORT SAVES** (in the launcher, or **SAVE EXPORT** in the in-game menu) writes them to a zip in a folder you choose. **IMPORT SAVES** restores such a zip; the previous saves are kept as `saves.previous`.

## Known limits

- The floor and locust readouts follow the HUD's data, not every case of the HUD's drawing.
- The touch controls cover only the PAUSE button, not a full on-screen pad.
- Only version 1.1.3 of the game is supported.

## Credits

- **Void Stranger** by System Erasure (not included).
- **Butterscotch** by the Butterscotch authors, the GameMaker runner this app is built on (AGPL-3.0). Our patches to it are in `patches/butterscotch/`.
- Twinport: the app, the launcher, the import and save tools, the companion screen and the pixel font (original work).

## Licence and source

The app is licensed under the **GNU Affero General Public License, version 3** (see `LICENSE`), because Butterscotch is. The complete corresponding source is this repository plus the Butterscotch commit named in `NOTICE`; `scripts/fetch-butterscotch.sh` fetches that commit and applies `patches/butterscotch/`. See `NOTICE` for the third-party components; their licence texts are in the app under **LICENSES** in the launcher.

Building from source and development notes: `docs/DEVELOPMENT.md`. Release steps for maintainers: `RELEASING.md`.
