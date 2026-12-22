package io.github.twinportgames.updater

/** One asset of a GitHub release. */
data class ReleaseAsset(val name: String, val url: String, val size: Long)

/** A GitHub release as the updater reads it (`releases/latest` or one entry of the list). */
data class ReleaseInfo(
    val tag: String,
    val name: String,
    val notes: String,
    val prerelease: Boolean,
    val draft: Boolean,
    val pageUrl: String,
    val assets: List<ReleaseAsset>,
) {
    fun asset(name: String): ReleaseAsset? = assets.firstOrNull { it.name == name }
    /** The app's APK: `<repo>-<version>.apk` (ADR 0021 amendment), e.g. `twinport-sisyphus-0.2.0.apk`. */
    fun apkAsset(repoName: String): ReleaseAsset? = assets.firstOrNull { apkNameRegex(repoName).matches(it.name) }
}

/** Contents of the release's `update.json` (ADR 0021). */
data class UpdateManifest(
    val versionCode: Long,
    val minUpdaterVersion: Int,
    val needsReimport: Boolean,
    val minAndroid: Int?,
)

/** Everything the UI and downloader need about an update that is newer than the installed app. */
data class UpdateOffer(
    val release: ReleaseInfo,
    val manifest: UpdateManifest,
    val apk: ReleaseAsset,
    val sha256: String,
) {
    val versionCode: Long get() = manifest.versionCode
    val notes: String get() = release.notes
    val needsReimport: Boolean get() = manifest.needsReimport
}

class ParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The only asset name taken as the APK; Obtainium's filter is the same pattern. */
fun apkNameRegex(repoName: String) = Regex("^" + Regex.escape(repoName) + "-[0-9][0-9.]*\\.apk$")
