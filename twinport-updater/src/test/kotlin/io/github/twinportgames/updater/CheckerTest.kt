package io.github.twinportgames.updater

import org.junit.Assert.*
import org.junit.Test

class CheckerTest {
    private val repo = "twinportgames/twinport-app"
    private val base = "https://github.com/$repo/releases/download"
    private val sha = "c".repeat(64)
    private val fetcher = FakeFetcher()
    private val clock = Clock()
    private val store = MemoryStore()
    private val prefs = UpdatePrefs(store).also { it.autoCheck = true } // the default is off (P7)

    private fun config(installed: Long = 1, sdk: Int = 34) = UpdaterConfig(repo, installed, sdk)
    private fun checker(installed: Long = 1, sdk: Int = 34) = UpdateChecker(config(installed, sdk), prefs, fetcher, clock)

    private fun releaseJson(tag: String, pre: Boolean = false, apk: String = "twinport-app-1.0.apk") = """{"tag_name":"$tag","prerelease":$pre,"body":"What is new",
        "assets":[{"name":"$apk","browser_download_url":"$base/$tag/$apk","size":5},
                  {"name":"update.json","browser_download_url":"$base/$tag/update.json","size":5},
                  {"name":"SHA256SUMS","browser_download_url":"$base/$tag/SHA256SUMS","size":5}]}"""

    private fun publish(tag: String, code: Long, extra: String = "", pre: Boolean = false, apk: String = "twinport-app-1.0.apk"): String {
        fetcher.texts["$base/$tag/update.json"] = """{"versionCode":$code$extra}"""
        fetcher.texts["$base/$tag/SHA256SUMS"] = "$sha  $apk\n"
        return releaseJson(tag, pre, apk)
    }

    private fun latest(json: String) { fetcher.texts[UpdateUrls.releaseLatest(config())] = json }

    @Test fun offersNewerVersion() {
        latest(publish("v2", 2))
        val r = checker().check(automatic = true) as CheckResult.Available
        assertEquals(2, r.offer.versionCode)
        assertEquals(sha, r.offer.sha256)
        assertEquals("What is new", r.offer.notes)
    }

    @Test fun sameOrOlderIsUpToDate() {
        latest(publish("v1", 1))
        assertEquals(CheckResult.UpToDate, checker(installed = 1).check(true))
        clock.now += UpdateChecker.DAY_MS
        assertEquals(CheckResult.UpToDate, checker(installed = 5).check(true))
    }

    @Test fun throttleIsDaily() {
        latest(publish("v2", 2))
        assertTrue(checker().check(true) is CheckResult.Available)
        clock.now += UpdateChecker.DAY_MS - 1
        assertEquals(CheckResult.Throttled, checker().check(true))
        clock.now += 1
        assertTrue(checker().check(true) is CheckResult.Available)
    }

    @Test fun failedCheckStillThrottles() {
        assertTrue(checker().check(true) is CheckResult.Failed)
        assertEquals(CheckResult.Throttled, checker().check(true))
    }

    @Test fun manualIgnoresThrottleOffSwitchAndSkip() {
        latest(publish("v2", 2))
        prefs.autoCheck = false
        prefs.skippedVersionCode = 2
        assertEquals(CheckResult.Disabled, checker().check(true))
        assertTrue(checker().check(false) is CheckResult.Available)
        assertTrue(checker().check(false) is CheckResult.Available) // no throttle for manual
    }

    @Test fun offSwitchStopsNetwork() {
        prefs.autoCheck = false
        assertEquals(CheckResult.Disabled, checker().check(true))
        assertTrue(fetcher.requested.isEmpty())
    }

    @Test fun skipVersionOnlySkipsThatVersion() {
        latest(publish("v2", 2))
        prefs.skippedVersionCode = 2
        assertTrue(checker().check(true) is CheckResult.Skipped)
        clock.now += UpdateChecker.DAY_MS
        latest(publish("v3", 3))
        assertTrue(checker().check(true) is CheckResult.Available)
    }

    @Test fun preReleaseIgnoredByDefaultFromLatest() {
        latest(publish("v2-rc.1", 2, pre = true))
        assertEquals(CheckResult.UpToDate, checker().check(true))
    }

    @Test fun includeTestBuildsReadsTheList() {
        prefs.includeTestBuilds = true
        val stable = publish("v2", 2)
        val rc = publish("v3-rc.1", 3, pre = true)
        fetcher.texts[UpdateUrls.releaseList(config())] = "[$rc,$stable]"
        val r = checker().check(true) as CheckResult.Available
        assertEquals(3, r.offer.versionCode)
    }

    @Test fun minAndroidAndMinUpdater() {
        latest(publish("v2", 2, ""","minAndroid":35"""))
        assertEquals(CheckResult.Reason.ANDROID_TOO_OLD, (checker(sdk = 34).check(false) as CheckResult.Unsupported).reason)
        assertTrue(checker(sdk = 35).check(false) is CheckResult.Available)
        latest(publish("v3", 3, ""","minUpdaterVersion":${UPDATER_VERSION + 1}"""))
        assertEquals(CheckResult.Reason.UPDATER_TOO_OLD, (checker().check(false) as CheckResult.Unsupported).reason)
    }

    @Test fun malformedAssetsFailSilently() {
        latest(publish("v2", 2))
        fetcher.texts["$base/v2/SHA256SUMS"] = "garbage"
        assertTrue(checker().check(false) is CheckResult.Failed)
        latest(publish("v2", 2, apk = "other-name.apk"))
        assertTrue(checker().check(false) is CheckResult.Failed)
        fetcher.texts["$base/v2/SHA256SUMS"] = "$sha  something-else.apk"
        latest(releaseJson("v2"))
        assertTrue(checker().check(false) is CheckResult.Failed)
    }

    @Test fun assetFromAnotherRepoRejected() {
        latest(publish("v2", 2).replace("twinportgames/twinport-app", "evil/repo"))
        assertTrue(checker().check(false) is CheckResult.Failed)
    }

    @Test fun apiBaseOverrideOnlyWhenDebuggable() {
        val c = UpdaterConfig(repo, 1, 34, apiBase = "http://127.0.0.1:8000/", debuggable = false)
        assertEquals(DEFAULT_API_BASE, c.effectiveApiBase)
        val d = c.copy(debuggable = true)
        assertEquals("http://127.0.0.1:8000", d.effectiveApiBase)
        assertTrue(UpdateUrls.isOwnAsset(d, "http://127.0.0.1:8000/assets/x.apk"))
        assertFalse(UpdateUrls.isOwnAsset(c, "http://127.0.0.1:8000/assets/x.apk"))
        assertFalse(UpdateUrls.isOwnAsset(c, "https://github.com/other/repo/releases/download/v1/x.apk"))
        assertFalse(UpdateUrls.isOwnAsset(c, "https://github.com/$repo/releases/download/../../x"))
        assertTrue(UpdateUrls.isOwnAsset(c, "https://github.com/$repo/releases/download/v1/x.apk"))
        assertFalse(UpdateUrls.isAllowedRedirect(c, "https://evil.example/x"))
        assertTrue(UpdateUrls.isAllowedRedirect(c, "https://objects.githubusercontent.com/x"))
    }

    @Test fun autoCheckOffByDefaultManagedOrNot() {
        val label = InstallSource.managerLabel(FakeInstallSource("dev.imranr.obtainium"))
        assertEquals("Obtainium", label)
        val managed = UpdatePrefs(MemoryStore())
        assertFalse(managed.autoCheck)
        managed.autoCheck = true // explicit toggle wins
        assertTrue(managed.autoCheck)
        // the manual check always works
        latest(publish("v2", 2))
        val c = UpdateChecker(config(), UpdatePrefs(MemoryStore()), fetcher, clock)
        assertEquals(CheckResult.Disabled, c.check(true))
        assertTrue(c.check(false) is CheckResult.Available)
    }

    @Test fun installSourceLabels() {
        assertEquals("Obtainium", InstallSource.managerLabel(FakeInstallSource("dev.imranr.obtainium.fdroid")))
        assertEquals("Recompa", InstallSource.managerLabel(FakeInstallSource("io.github.kalasyan.recompa")))
        assertNull(InstallSource.managerLabel(FakeInstallSource("com.android.vending")))
        assertNull(InstallSource.managerLabel(FakeInstallSource(null)))
        assertEquals("X", InstallSource.managerLabel(FakeInstallSource("a.b"), mapOf("a.b" to "X")))
        assertFalse("auto-check is off by default (P7, provisional)", UpdatePrefs(MemoryStore()).autoCheck)
    }
}
