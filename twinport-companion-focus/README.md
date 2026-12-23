# twinport-companion-focus

Keeps a port's companion window on the second display and the controller on the game (ADR 0015, ADR 0003). Kotlin Android library, minSdk 30, no dependencies. The rules (`CompanionInput`, `FocusPolicy`, `CoverLifecycle`, `HeldKeys`) are Android-free and JVM-tested; `CompanionPresentation` and `CompanionHost` are the platform glue. Source lives here; port repos carry a vendored copy of this directory and never edit it.

## Why

Android sends keys to the input dispatcher's **focused display**. On the Duo (2026-12-22, UFO 50 RC and Sisyphus) the pad drove the system's lower-screen launcher (Cocoon) instead of the game: `dumpsys input` showed `FocusedDisplayId: 2` while the game's window still held window focus on display 0. Display focus moves when a **focusable** window on the other display is touched, or when an activity is started there. So:

- **Cover the second display the whole time the app is in front**, with a window that cannot take keys. A touch on such a window moves no focus (AOSP `WindowManagerService.onPointerDownOutsideFocusLocked`, android16-release line 9035, returns early when `receiveFocusFromTapOutside()` is false; `WindowState.canReceiveKeys`, line 2829, tests `FLAG_NOT_FOCUSABLE`).
- **Only while in front**: the cover goes at `onStop` and on finish, so nothing of ours stays on the lower screen after Home.
- **Take focus back** if it still gets away, and release held keys when it does.

## The system focus lock (Retroid)

The 2026-12-22 incident's actual cause: the Duo's screen focus mode was **locked to the bottom screen**. Retroid's input routing then sends controller keys to the focused window of display 2 whatever Android's own display focus says. `Settings.System screen_focus_lock` (any app can read it; fallback property `persist.sys.input.dispaly`, the vendor's spelling): 0 Auto, 1 locked top, 2 locked bottom. `CompanionHost` reads it at start and observes it.

- **Auto and locked top**: the design below (unfocusable cover, focus guard).
- **Locked bottom**: the companion window becomes **focusable**, so it is the window that receives the controller, and hands every key and joystick event to the host. The focus guard is off. A host whose engine stops on window-focus loss passes `forwardWhenLockedBelow = false` and shows a hint from `onFocusLock` instead ("Set screen focus to Auto or Top").

## Integration (five lines)

```kotlin
private val companion = CompanionHost(this, content = { p -> MyCompanionView(p.context) }, onChanged = { dual -> useDrawer(!dual) })
// Safe as a field initializer: the host looks up system services lazily (first use is in onStart).
// Versions up to 26f7b35 called getSystemService in the constructor, which throws before Activity.onCreate.
override fun onStart() { super.onStart(); companion.onStart() }      override fun onStop() { super.onStop(); companion.onStop() }
override fun onResume() { super.onResume(); companion.onResume() }   override fun onPause() { super.onPause(); companion.onPause() }
override fun onDestroy() { companion.onFinish(); super.onDestroy() } override fun onWindowFocusChanged(f: Boolean) { super.onWindowFocusChanged(f); companion.onWindowFocusChanged(f) }
override fun onTopResumedActivityChanged(top: Boolean) { super.onTopResumedActivityChanged(top); companion.onTopResumedActivityChanged(top) }
```

Every activity of the port gets its own `CompanionHost` (launcher, browser, game). Optional: call `companion.trackKey(e)` in `dispatchKeyEvent` and `companion.trackMotion(e)` in `dispatchGenericMotionEvent`; on focus loss the host then sends a cancelled `ACTION_UP` for every held key and one centred joystick event through the activity's own dispatch. The library's manifest adds the normal permission `REORDER_TASKS`.

## What it does

- **`CompanionPresentation`**: `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL`, hides the second display's system bars, and wraps the window's `Window.Callback`: any key or joystick-class motion event it receives is handed to the host activity (`dispatchKeyEvent`, `dispatchGenericMotionEvent`). Touch, mouse and stylus stay with the companion. Text entry (Sisyphus notes, Void Stranger's notebook WRITE tool) is the `TextEntry` state machine: the window **holds the focus** while it is armed or typing, which makes it focusable and stands the focus guard down (no reclaim, no reshow). `armTextEntry(true)` when a text tool is selected, before the touch that starts a note: Android gives the keyboard only to the focused window of the focused display, and display focus moves to the companion's screen only when a touch lands on a window that is already focusable. `setTextEntry(true, editView)` starts typing: the edit view takes focus and the keyboard is asked for at once, at window focus, at the next touch and on timed retries (about 2 s) until it is up; the keyboard's keys and Back stay with the companion, the controller's still go to the host. `setTextEntry(false)`, on done, Back or a tap outside the edit, hides the keyboard; `armTextEntry(false)` (or `setTextEntry(false)` on a window that was never armed) makes the window unfocusable again and takes the controller back once, without replacing the cover window. A port that only calls `setTextEntry` still works, but its keyboard may need a second tap. Without typing mode an unfocusable window cannot hold the keyboard: it closes at the next tap.
- **Cover lifecycle**: shown at `onStart`, kept through `onPause`, dismissed at `onStop` and on finish. Between two of our activities the incoming one shows its cover first, and the outgoing one's stays **underneath until the incoming window has drawn its first frame** (`ViewTreeObserver.registerFrameCommitCallback`, plus 50 ms for the frame to reach the glass; at most 500 ms after the claim, so a window that never draws cannot leave two up). `Presentation.show()` only adds the window: dismissing the old cover in the same call left two frames of the home screen at PLAY (Duo, 24 Dec RCs). The outgoing activity's own `onStop` inside that time does not take its cover down; `onDestroy` does, at once. If the incoming cover goes before it drew, the outgoing activity keeps the cover when it is still started. An activity with no cover (single-screen) never claims, so the other's cover goes at its own `onStop` as before. The rule is `CoverOwners` (one per process, JVM-tested with a fake timer). `reshow()` (focus guard) goes through the same handoff: the new window is shown above the old one, and the old one is dismissed after the new one's frame commit plus 50 ms, at most 500 ms later; a second reshow inside that time adds no third window, and a stop, a destroy or a lost display takes both down. Display added, removed or changed: the cover follows; a cover the system cancels is put back (at most 5 times in 10 s).
- **Focus guard**, only while resumed: on resume, on `onTopResumedActivityChanged(false)`, on window-focus loss, on a companion touch and on a key that arrived at the companion, it waits 300 ms and then, if the activity is resumed but **not top resumed**, calls `ActivityManager.moveTaskToFront(taskId, 0)` (fallback without the permission: `startActivity` of itself with `FLAG_ACTIVITY_REORDER_TO_FRONT` and `setLaunchDisplayId`), requests view focus, and re-shows the cover so it is above whatever was started over it. At most 4 reclaims in 10 s.

## Companion touch hook

`CompanionHost(..., onCompanionTouch: ((MotionEvent) -> Unit)? = null)`, also a `var` (`companion.onCompanionTouch = { e -> ... }`). It is called for **every** touch event on the companion window (all actions, not only the first DOWN), before the companion's views see it, and it is read at call time, so it works whether it is set before or after `show()` and whatever order the `content` lambda runs in. It never consumes the event. Underneath, the host wires it to `CompanionPresentation.onTouchEvent`. The older `CompanionPresentation.onTouch` (DOWN only, no event; the host uses it to kick the focus guard) is unchanged and still chains: `CompanionInput.relayTouch` runs the event callback first, then `onTouch` on DOWN.

## Consumers

UFO 50 (first, launcher and game), then Sisyphus and Ay Caramba (several activities, notes), Void Stranger (notebook WRITE tool: replace its bare `showSoftInput` with `setTextEntry`).

## Limits

- **Not yet verified on a device** (written 2026-12-22 without Duo access). To confirm: `moveTaskToFront` moves `FocusedDisplayId` back to 0; `onTopResumedActivityChanged(false)` arrives when display 2 takes focus; the re-shown cover ends up above an activity started on display 2. For locked bottom: that the focusable companion receives the pad, and whether the host on display 0 keeps window focus meanwhile (if it gets `onWindowFocusChanged(false)` and the engine pauses, that port opts out).
- Window focus is per display, so `hasWindowFocus()` does not tell whether the controller reaches us; top-resumed state is the signal. If the shade or a system dialog takes focus we are still top resumed and the guard does nothing, on purpose.
- `View.requestFocus()` alone never moves display focus. Without a task reorder only a user touch on the game's screen does.
- A focusable window of another app above ours on the second display (an app started from the lower-screen launcher, the system's navigation bar there) can still take display focus when touched. The guard takes it back within about 300 ms; it cannot prevent it.
- **Keyboard placement, to verify on the Duo:** Android shows the soft keyboard on the display of the focused editor only when that display's IME policy is local (displays that support system decorations); otherwise it falls back to the default display. The Duo's second display has its own navigation bar, so local is expected. Either way the text goes to the note.
- After Home or Recents nothing is reclaimed and the cover is gone: the lower screen belongs to the system again.
