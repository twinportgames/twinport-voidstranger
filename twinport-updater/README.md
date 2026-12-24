# twinport-updater

The shared in-app updater for every Twinport app (ADR 0021). Kotlin Android library, minSdk 30, no third-party dependencies (`HttpURLConnection` and the platform's `org.json` only). The core repo holds the source here; each port repo carries a vendored copy.

**Do not edit the vendored copy in a port repo.** Change it here, then run `uv run --project tools portkit sync-updater <port-repo>`; it writes `UPDATER_SOURCE` with the core commit.

## What it does

- Checks only the app's own repo (`https://api.github.com/repos/<owner>/<repo>/releases/latest`; the release list when "Include test builds" is on). Anonymous GET, User-Agent `Twinport-Updater/<ver>`, no other headers, no identifiers.
- `checkIfDue(ui)`: at most once a day, and only when `prefs.autoCheck` is on, which it is **not** by default (P7, provisional: see `docs/provisional-picks.md`). `checkNow(ui)`: manual; ignores the throttle, the off switch and skip-version. A failed check is silent (retry next day).
- `cancelDownload()` / `isDownloading` stop a download in progress (P10); the partial file is deleted and `UpdateUi.showCancelled()` fires.
- Offers an update when `update.json.versionCode` is newer than the installed versionCode, and the device and updater can take it (`minAndroid`, `minUpdaterVersion`).
- Downloads to the cache dir, then verifies the SHA-256 against `SHA256SUMS` and that the APK's signing certificate equals the installed app's (`getPackageArchiveInfo` + `GET_SIGNING_CERTIFICATES`). Optional pin: `expectedCertSha256`; if set, the signer must equal BOTH the pin and the installed cert. Any failure deletes the file.
- Installs through the `PackageInstaller` session API. If "install unknown apps" is off, `UpdateUi.showNeedsInstallPermission` fires; the user grants it themselves, it is never automated.
- Known update managers (Obtainium, Recompa) that installed the app: `settingsState` (P9, provisional) says to hide the manual-check row (`showCheckNow == false`) and show `infoLine` ("Updates managed by Obtainium") instead. The auto-check row stays so the user can switch the in-app updater on; `checkNow` itself still works. Installs through Shizuku or root may report another installer.

## Integration checklist (per app)

1. **Manifest:** the library's manifest declares `INTERNET` and `REQUEST_INSTALL_PACKAGES`, which merge into the app. This permission is why Android asks the user to allow "install unknown apps".
2. **Settings, native style:** two rows drawn by the app's own UI kit, bound to the updater: "Automatic update check" (`updater.prefs.autoCheck`, off by default) and "Check for updates now" (calls `checkNow`). There is no "Include test builds" row (P8, provisional); the pref stays in the module, off. Strings: `R.string.twinport_updater_auto_check`, `twinport_updater_check_now`. Read `updater.settingsState`: if `showCheckNow` is false, draw `infoLine` (information, not focusable) in place of the check row. No widgets come from the module.
3. **Launcher screen only:** call `checkIfDue` from the launcher's `onResume`. Never from a game session, never from a service.
4. **Manual button:** the "Check for updates now" row.
5. **`needsReimport`:** apps with an import flow return a `ReimportHandler` from `UpdateUi.reimport`: `offerSaveExport(proceed)` shows the save-export offer (ADR 0006) before the download, `onNeedsReimport()` sends the user to the IMPORT flow on the first launcher screen after the update. Apps with no import flow (Sisyphus, Ay Caramba) leave it `null`; nothing waits on it.
6. Debug and spike builds have no updater. Helper-built apps (Obra Dinn, Parabox) only show a notice linking to the release page; do not use the installer.

## Glue (about 30 lines)

```kotlin
// Application or launcher Activity
val updater = TwinportUpdater.create(
    context = this,
    repo = "twinportgames/twinport-sisyphus",
    expectedCertSha256 = "5db2f222cf518aa5579b8147cd09a6ccd5e33a32fc92a696c6484e9375460e61", // series cert; optional
    apiBase = if (BuildConfig.DEBUG) "http://127.0.0.1:8000" else null,                    // honoured only if debuggable
)

val ui = object : UpdateUi {
    override val reimport: ReimportHandler? = null          // or your handler
    override fun showAvailable(offer: UpdateOffer, choices: UpdateChoices) {
        // Draw your native dialog: offer.release.tag, offer.notes, buttons:
        //   Update -> choices.update(), Later -> choices.later(), Skip this version -> choices.skipThisVersion() (offer screen only)
    }
    override fun showProgress(done: Long, total: Long) { /* bar with CANCEL -> updater.cancelDownload(); total is -1 when unknown */ }
    override fun showCancelled() { /* back to Settings */ }
    override fun showError(reason: UpdateFailure, message: String) { /* words per reason; SIGNATURE_MISMATCH: BACK only */ }
    override fun showUpToDate() { /* manual check only */ }
    override fun showCheckProblem(result: CheckResult) { /* manual check only */ }
    override fun showNeedsInstallPermission(openSettings: () -> Unit) { /* explain, then openSettings() on OK */ }
}

override fun onResume() { super.onResume(); updater.checkIfDue(ui) }   // launcher screen only
settingsCheckNowRow.onClick { updater.checkNow(ui) }
```

Settings rows read and write `updater.prefs.autoCheck` and `updater.prefs.includeTestBuilds` (plain booleans, stored in the `twinport_updater` SharedPreferences file).

## What a release must carry

`<repo>-<version>.apk` (e.g. `twinport-sisyphus-0.2.0.apk`), `SHA256SUMS`, `update.json`. Generate the last two:

```
uv run --project tools portkit release-assets twinport-sisyphus-0.2.0.apk --version-code 2 [--needs-reimport] [--min-android 33]
```

## Testing an update end to end

Needs a debuggable build of the app with `apiBase` set (ignored in release builds) and cleartext HTTP to the test server allowed in the debug build only (a debug-source-set `network_security_config` permitting `127.0.0.1`, or `android:usesCleartextTraffic="true"` in a debug manifest). Updates must be signed with the same key as the installed app, so use one signing config for both.

1. Build the app with `versionCode = 1` and install it: `adb install --no-incremental app-v1.apk`.
2. Build the same app with `versionCode = 2`, signed with the same key, named `<repo>-0.2.0.apk`, into a folder `rel/`.
3. `uv run --project tools portkit release-assets rel/<repo>-0.2.0.apk --version-code 2`; optionally write `rel/notes.md`.
4. `uv run android/twinport-updater/testserver/serve.py rel --tag v0.2.0` (serves on 127.0.0.1:8000; stop it with Ctrl-C).
5. `adb reverse tcp:8000 tcp:8000`, open the app, tap "Check for updates now". Expect the dialog with the notes, a progress bar, then the install. Negative tests: edit one byte of the APK in `rel/` (SHA error), or sign it with a different key (certificate error); both delete the download and install nothing.

## Obtainium (recommended route)

Obtainium works with our GitHub Releases as they are. Users who prefer it can leave the in-app check off (it is off by default for everyone, P7). Put the button in each repo's README:

```
uv run --project tools portkit obtainium-badge twinportgames twinport-sisyphus Sisyphus
```

It prints Markdown linking to the https redirect page (GitHub strips custom schemes): `https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/<URL-encoded JSON>` with the JSON `{id,url,author,name,additionalSettings}`. `additionalSettings` is a JSON string holding `apkFilterRegEx` = `^<repo>-[0-9][0-9.]*\.apk$`, so only the APK is picked and not `SHA256SUMS` or `update.json`.

Verified against: https://wiki.obtainium.imranr.dev/deep_links/ (the `obtainium://app/<url-encoded JSON>` form and the minimum fields `id,url,author,name`), and https://github.com/ImranR98/apps.obtainium.imranr.dev/blob/main/BADGING.md (the redirect form, the `r=` encoding, self-badging without a directory listing). That `apkFilterRegEx` is the settings key was confirmed in Obtainium's source (https://github.com/ImranR98/Obtainium/blob/main/lib/app_sources/github.dart, `additionalSettings['apkFilterRegEx']`).

**Not verified:** Obtainium's docs do not document `additionalSettings` keys or that its value is a JSON-encoded string (this matches Obtainium's own export format as I know it, but I could not confirm it from the pages above). Open the generated link on a device with Obtainium and check the filter in the import dialog before the first public use.

**Badge image:** BADGING.md says to host `assets/graphics/badge_obtainium.png` from the Obtainium repo yourself and not hotlink it. The command defaults to `docs/badge_obtainium.png` (`--badge` changes it); add that file to each repo. Not downloaded here.

F-Droid does not apply for now (series-key APKs that need the user's game files).

## Tests

`./gradlew :twinport-updater:test` from `android/` (inside the build lock, `--max-workers=2`). JVM tests cover version comparison, throttle, off switch and its off default, skip, download cancel, the managed settings state (`TwinportUpdaterTest`), parsing (including malformed input), pre-release filtering, SHA and certificate mismatch (certificates behind the `CertSource` interface), the pin, the debug-only base-URL override and install-source detection. `uv run --project tools pytest` covers the portkit commands.
