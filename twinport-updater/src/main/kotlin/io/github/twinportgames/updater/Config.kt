package io.github.twinportgames.updater

/** Bump when `update.json` gains a field an older updater could not honour. Compared with `minUpdaterVersion`. */
const val UPDATER_VERSION = 1

const val DEFAULT_API_BASE = "https://api.github.com"

/**
 * @param repo `owner/name` of the app's own repo, e.g. `twinportgames/twinport-sisyphus`.
 * @param installedVersionCode the running app's versionCode.
 * @param deviceSdk `Build.VERSION.SDK_INT`.
 * @param expectedCertSha256 optional pin (lowercase hex SHA-256 of the signing certificate). When set, the downloaded APK's
 *   signer must equal BOTH this and the installed app's certificate.
 * @param apiBase test-server base URL. Honoured only when [debuggable] is true (the app passes its FLAG_DEBUGGABLE).
 */
data class UpdaterConfig(
    val repo: String,
    val installedVersionCode: Long,
    val deviceSdk: Int,
    val expectedCertSha256: String? = null,
    val apiBase: String? = null,
    val debuggable: Boolean = false,
) {
    /** The base URL actually used: the override only in a debuggable app. */
    val effectiveApiBase: String get() = if (debuggable && !apiBase.isNullOrBlank()) apiBase.trimEnd('/') else DEFAULT_API_BASE
    val usingOverride: Boolean get() = effectiveApiBase != DEFAULT_API_BASE
}

/** Where downloads may come from (ADR 0021: only the app's own release assets on github.com). */
object UpdateUrls {
    private val REDIRECT_HOSTS = setOf("github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    fun releaseLatest(c: UpdaterConfig) = "${c.effectiveApiBase}/repos/${c.repo}/releases/latest"
    fun releaseList(c: UpdaterConfig) = "${c.effectiveApiBase}/repos/${c.repo}/releases?per_page=20"

    /** Is [url] an acceptable first URL for an asset of this app's repo? */
    fun isOwnAsset(c: UpdaterConfig, url: String): Boolean {
        if (c.usingOverride) return url.startsWith(c.effectiveApiBase + "/")
        val m = Regex("^https://github\\.com(/[^?#]*)").find(url) ?: return false
        val path = m.groupValues[1]
        return path.startsWith("/${c.repo}/releases/download/") && !path.contains("..")
    }

    /** Is [url] acceptable as a redirect target of an asset download? */
    fun isAllowedRedirect(c: UpdaterConfig, url: String): Boolean {
        if (c.usingOverride && url.startsWith(c.effectiveApiBase + "/")) return true
        val m = Regex("^https://([^/:?#]+)").find(url) ?: return false
        return m.groupValues[1].lowercase() in REDIRECT_HOSTS
    }
}
