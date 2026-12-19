# Shared core code, copied for now

ADR 0013 puts the shared features in a core library that every app includes. That library does not exist yet, so `core/` here is a **copy** of the engine-independent parts of `twinport-sisyphus/core` (as of its 2026-12-18 state). It should be extracted into one shared library later; until then the two copies can drift.

| File in `core/` | Origin | Changes |
|---|---|---|
| `TouchControls.kt` | `core/TouchControls.kt` | package only |
| `Notebook.kt`, `NotebookStore.kt`, `NotebookHooks.kt`, `NotebookView.kt`, `NotebookTest.kt` | Sisyphus commit 5b66524 (paged notebook, `CORE-CHANGES.md`) | package only; replaces `NotepadView`. `PixelButton.textSizePx` was added for it. **A simplified browse/edit notebook UI is in progress in Sisyphus: re-sync these files when it lands.** |
| `CompanionPresentation.kt` | `core/CompanionPresentation.kt` | also forwards joystick-motion events (the Duo's D-pad is a hat axis), so the controller keeps working after a touch on the companion screen moved focus |
| `PixelViews.kt` | `core/PixelViews.kt` (`PixelStyle`, `PixelButton`) and `core/PauseMenuView.kt` | rewritten to draw text with `PixelFont`; menu generalised to `MenuModel` / `PixelMenuView`; added `PixelLabel`, `DitherBar`; focus support for D-pad navigation |
| `PixelFont.kt` | new | original 5x7 bitmap font, so text is crisp pixels and no game font is needed |
| `TouchControlsTest.kt` | Sisyphus `ControlsTest.kt` | only the touch-controls tests |

Not copied: `GenericCompanion`, the PuzzleScript companion registry, `PauseMenuModel` (Sisyphus-specific entries).

Extraction notes: the package here is `io.github.twinportgames.core`, chosen so the move needs no rename; Sisyphus still uses `io.github.twinportgames.sisyphus.core`. The notepad's page key is a plain string, which suits both per-level (Sisyphus) and per-floor (Void Stranger) use.
