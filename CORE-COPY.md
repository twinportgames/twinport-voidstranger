# Shared core code, copied for now

ADR 0013 puts the shared features in a core library that every app includes. That library does not exist yet, so `core/` here is a **copy** of the engine-independent parts of `twinport-sisyphus/core` (as of its 2026-12-18 state). It should be extracted into one shared library later; until then the two copies can drift.

| File in `core/` | Origin | Changes |
|---|---|---|
| `Notebook.kt`, `NotebookStore.kt`, `NotebookHooks.kt`, `NotebookView.kt`, `NotebookTest.kt` | Sisyphus commit 6e7bcf4 (paged notebook with browse and edit modes, `CORE-CHANGES.md`) | package only; replaces `NotepadView`. `PixelButton.textSizePx` was added for it. **Pending re-sync (ADR 0015 applied app-side already: `CompanionPresentation` is `FLAG_NOT_FOCUSABLE`, no L1/R1 routing, Select goes to the game, held keys released on focus change):** the Sisyphus commit "Notebook: no focus model, L1/R1 always flip, no stuck keys" had not landed when this was written. When it does, copy the same files again and make the Presentation window `FLAG_NOT_FOCUSABLE` in `CompanionPresentation`. Before that, check whether Void Stranger needs L1/R1: its input step (`obj_game_Step_1`) polls `gp_shoulderl/r` (32773/32774), and whether any action binds them is unverified, so ask before taking them away from the game. |
| `CompanionPresentation.kt` | `core/CompanionPresentation.kt` | also forwards joystick-motion events (the Duo's D-pad is a hat axis), so the controller keeps working after a touch on the companion screen moved focus |
| `PixelViews.kt` | `core/PixelViews.kt` (`PixelStyle`, `PixelButton`) and `core/PauseMenuView.kt` | rewritten to draw text with `PixelFont`; menu generalised to `MenuModel` / `PixelMenuView`; added `PixelLabel`, `DitherBar`; focus support for D-pad navigation |
| `PixelFont.kt` | new | original 5x7 bitmap font, so text is crisp pixels and no game font is needed |

Not copied: `GenericCompanion`, the PuzzleScript companion registry, `PauseMenuModel` (Sisyphus-specific entries).

Extraction notes: the package here is `io.github.twinportgames.core`, chosen so the move needs no rename; Sisyphus still uses `io.github.twinportgames.sisyphus.core`. The notepad's page key is a plain string, which suits both per-level (Sisyphus) and per-floor (Void Stranger) use.

`CompanionPresentation` changed again: it no longer forwards key or motion events (touch-only, ADR 0015) and has `setTextFocus` for typing a note. The `NotebookView` copy here already had its L1/R1 handling, focus model and "L1 R1" hint removed (touch-only); take the Sisyphus version when the Sisyphus commit "Companion touch-only (ADR 0015)" is synced.

Local change to sync back to Sisyphus: `NotebookView.button()` makes its buttons non-focusable, so the touch-only companion no longer draws the `>` focus marker (it showed as a stray `> ◀` on the first button).

Removed here (2026-12-20): `TouchControls.kt` and its test. The on-screen PAUSE button is gone from every game (ADR 0012 amendment), so the Auto/On/Off setting has nothing left to control.

Local change (2026-12-22): `NativeView` draws nothing until `onSizeChanged` has given a real size (`NativeScale.sized`), so the companion's first frame is never laid out at the default scale (the notepad flush left for a split second). `CompanionPresentation.kt` is no longer used: the window comes from `twinport-companion-focus`.

Correction (2026-12-23): that `NativeView` guard never fires (Android sizes a view before it draws it), and it was not the cause. The notepad's first frame was flush left because `VsCompanion` rendered the canvas in its constructor before its `pageX` property was initialised; fixed in `VsCompanion` and pinned by `CompanionFirstFrameTest` (Robolectric).
