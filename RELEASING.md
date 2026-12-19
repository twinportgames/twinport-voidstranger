# Releasing

Checklist for a maintainer. **Every step that touches GitHub (creating the repo, pushing, tagging, publishing a release, adding a topic) needs the owner's explicit approval first.** Do none of them on your own.

## Before building

- [ ] The release key exists: `~/.twinport/twinport-release.jks`, with `TWINPORT_KEYSTORE`, `TWINPORT_KEY_ALIAS`, `TWINPORT_STORE_PASSWORD` and `TWINPORT_KEY_PASSWORD` in `~/.gradle/gradle.properties` (mode 0600). `recomp-building/scripts/make-release-key.sh` in the Twinport core repo makes it once for the whole series (ADR 0006). The passwords are in the password manager and the `.jks` is copied to an offline drive.
- [ ] `versionName` and `versionCode` in `app/build.gradle.kts` are bumped, and `release/recompa.json` still matches the supported build.
- [ ] `git status` is clean, and the pinned Butterscotch commit and `patches/butterscotch/` rebuild the engine: `scripts/fetch-butterscotch.sh` in a fresh clone.
- [ ] `./gradlew test` passes.

## Build and check

1. Build: `scripts/build.sh assembleRelease`. The APK is in `app/build/outputs/apk/release/`. If the build prints that signing is not configured, the APK is unsigned: stop and fix the properties.
2. Verify the signature: `apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk` (from the Android SDK build-tools). It must report a verified v2 or later signature, and the SHA-256 certificate digest must equal the fingerprint the key wizard printed. Never ship an APK signed with the debug key.
3. Check the contents: no `.win`, `.dat`, `.ogg`, `.csv` or `.ini` files, and no game art, in `unzip -l`.
4. Install it on a test device over a clean state, import the game, and play a few minutes.
5. Rename the APK to `twinport-voidstranger-<versionName>.apk` (it must match `asset_pattern` in `release/recompa.json`).

## Publish (with approval)

1. Create the GitHub repo in the `twinportgames` organisation and push.
2. Tag `v<versionName>` and create the release.
3. Attach the signed APK and `release/recompa.json` as release assets. Add the offline checksum (`shasum -a 256`) to the release notes.
4. Validate the manifest first: `uvx check-jsonschema --schemafile https://recompa.app/schema/recompa.json release/recompa.json`.
5. Add the GitHub topic `recompa` to the repo so the Recompa catalogue picks it up (the maintainer reviews it within hours).
6. Check the release page shows no game files, and that the source link in the release notes points at the tagged commit (AGPL: the source of the released build must be available).

## After

- The first signing key is pinned by Recompa. Never change the key; losing it forces every user to uninstall, which wipes saves.
