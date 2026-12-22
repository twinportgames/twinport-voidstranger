package io.github.twinportgames.updater

import java.io.IOException

sealed class CheckResult {
    /** Automatic check, but the user turned it off. */
    object Disabled : CheckResult()
    /** Automatic check, but one already ran in the last 24 hours. */
    object Throttled : CheckResult()
    object UpToDate : CheckResult()
    /** Automatic check found a newer version that the user chose to skip. */
    data class Skipped(val offer: UpdateOffer) : CheckResult()
    data class Available(val offer: UpdateOffer) : CheckResult()
    /** A newer version exists but this device or this updater cannot take it. */
    data class Unsupported(val reason: Reason, val offer: UpdateOffer) : CheckResult()
    data class Failed(val error: Throwable) : CheckResult()

    enum class Reason { UPDATER_TOO_OLD, ANDROID_TOO_OLD }
}

/** Fetches and evaluates the app's own latest release. Never throws; failures come back as [CheckResult.Failed]. */
class UpdateChecker(
    private val config: UpdaterConfig,
    private val prefs: UpdatePrefs,
    private val fetcher: Fetcher,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** [automatic] applies the off switch, the daily throttle and skip-version. A manual check ignores all three. */
    fun check(automatic: Boolean): CheckResult {
        val now = clock()
        if (automatic) {
            if (!prefs.autoCheck) return CheckResult.Disabled
            val last = prefs.lastCheckMillis
            if (now >= last && now - last < DAY_MS) return CheckResult.Throttled
        }
        // Record the attempt first, so a failing network retries tomorrow, not on every start.
        prefs.lastCheckMillis = now
        return try {
            evaluate(automatic)
        } catch (e: IOException) {
            CheckResult.Failed(e)
        } catch (e: ParseException) {
            CheckResult.Failed(e)
        }
    }

    private fun evaluate(automatic: Boolean): CheckResult {
        val release = fetchRelease() ?: return CheckResult.UpToDate
        val apk = release.apkAsset(config.repo.substringAfter('/')) ?: throw ParseException("release ${release.tag} has no <repo>-<version>.apk asset")
        val manifestAsset = release.asset("update.json") ?: throw ParseException("release ${release.tag} has no update.json")
        val sumsAsset = release.asset("SHA256SUMS") ?: throw ParseException("release ${release.tag} has no SHA256SUMS")
        for (a in listOf(apk, manifestAsset, sumsAsset)) {
            if (!UpdateUrls.isOwnAsset(config, a.url)) throw ParseException("asset ${a.name} is not from this app's own releases")
        }
        val manifest = ReleaseParser.parseUpdateJson(fetcher.getText(manifestAsset.url))
        if (manifest.versionCode <= config.installedVersionCode) return CheckResult.UpToDate
        val sha = ReleaseParser.parseSha256Sums(fetcher.getText(sumsAsset.url))[apk.name]
            ?: throw ParseException("SHA256SUMS does not list ${apk.name}")
        val offer = UpdateOffer(release, manifest, apk, sha)
        if (manifest.minUpdaterVersion > UPDATER_VERSION) return CheckResult.Unsupported(CheckResult.Reason.UPDATER_TOO_OLD, offer)
        val minAndroid = manifest.minAndroid
        if (minAndroid != null && minAndroid > config.deviceSdk) return CheckResult.Unsupported(CheckResult.Reason.ANDROID_TOO_OLD, offer)
        if (automatic && prefs.skippedVersionCode == manifest.versionCode) return CheckResult.Skipped(offer)
        return CheckResult.Available(offer)
    }

    private fun fetchRelease(): ReleaseInfo? =
        if (prefs.includeTestBuilds) {
            ReleaseParser.pick(ReleaseParser.parseReleaseList(fetcher.getText(UpdateUrls.releaseList(config))), true)
        } else {
            // `releases/latest` already excludes pre-releases; filter again in case a mirror or the test server does not.
            ReleaseParser.pick(listOf(ReleaseParser.parseRelease(fetcher.getText(UpdateUrls.releaseLatest(config)))), false)
        }

    companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}
