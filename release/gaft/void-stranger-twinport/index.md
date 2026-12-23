---
title: "Void Stranger (Twinport)"
description: "Native Android port of Void Stranger that runs from your own Steam copy, with a floor and notebook companion on the second screen."
date: "SUBMIT-DATE"
slug: "void-stranger-twinport"
category: "game"
project_page: "https://github.com/twinportgames/twinport-voidstranger"
tags:
  - pc
  - port
  - notes
  - controller
  - offline
---

## Description

Void Stranger for Android plays the PC puzzle adventure by System Erasure natively, using the open-source Butterscotch GameMaker runner. No game data is included: you import the files from your own Steam copy (Windows build 1.1.3), and the app checks every file before the game can start. It has no network access, ads or analytics. Part of the Twinport series of Android ports. Licence: AGPL-3.0.

## Features

- Native gamepad input with the game's own controller prompts.
- Second screen: the current floor and a paged notebook (page snapshots of the top screen, freehand ink and typed notes), styled like the game and showing nothing the game hasn't shown you. It is touch-only, so the controller always drives the game.
- Works on single-screen devices too; the companion panels move into a slide-out drawer.
- Saves persist across restarts.

## Setup guide

1. Install the APK from the project's Releases page (arm64, Android 11 or newer).
2. Copy the Void Stranger folder from your Steam library (the one with `data.win`) onto the device, as a folder or a zip.
3. Open the app and tap **IMPORT FOLDER** or **IMPORT ZIP**. The app copies and verifies the files.
4. Start the game. On a dual-screen handheld the companion appears on the second display.

## Tips

- On the title screen, hold A for about two seconds to start.
- The notebook's SHOT button snapshots the top screen onto the current page.

## Known issues

- Only Steam build 1.1.3 is supported; other versions import with a warning and may not work.
- Tested on the Retroid Pocket Duo. AYN Thor reports are welcome.
