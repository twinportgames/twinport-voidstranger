package io.github.twinportgames.updater

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Drives [TwinportUpdater] with the fake fetcher; every task runs inline. No network. */
class TwinportUpdaterTest {
    @get:Rule val tmp = TemporaryFolder()

    private val repo = "twinportgames/twinport-app"
    private val base = "https://github.com/$repo/releases/download/v2"
    private val bytes = "pretend apk".toByteArray()
    private val sha = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val series = "5".repeat(64)
    private val fetcher = FakeFetcher()
    private val prefs = UpdatePrefs(MemoryStore())
    private val config = UpdaterConfig(repo, 1, 34)

    private fun updater(label: String? = null, installer: UpdateInstaller? = null) = TwinportUpdater(
        config, prefs, label, fetcher, FakeCerts(setOf(series), setOf(series)), installer, tmp.root, { it() }, { it() },
    )

    private fun publish() {
        fetcher.texts[UpdateUrls.releaseLatest(config)] = """{"tag_name":"v2","prerelease":false,"body":"New",
            "assets":[{"name":"twinport-app-2.0.apk","browser_download_url":"$base/twinport-app-2.0.apk","size":${bytes.size}},
                      {"name":"update.json","browser_download_url":"$base/update.json","size":5},
                      {"name":"SHA256SUMS","browser_download_url":"$base/SHA256SUMS","size":5}]}"""
        fetcher.texts["$base/update.json"] = """{"versionCode":2}"""
        fetcher.texts["$base/SHA256SUMS"] = "$sha  twinport-app-2.0.apk\n"
        fetcher.files["$base/twinport-app-2.0.apk"] = bytes
    }

    private class Ui(val onOffer: (UpdateChoices) -> Unit = { it.update() }, val onProgress: () -> Unit = {}) : UpdateUi {
        val events = ArrayList<String>()
        val failures = ArrayList<UpdateFailure>()
        override fun showAvailable(offer: UpdateOffer, choices: UpdateChoices) { events += "offer"; onOffer(choices) }
        override fun showUpToDate() { events += "uptodate" }
        override fun showProgress(done: Long, total: Long) { events += "progress"; onProgress() }
        override fun showError(reason: UpdateFailure, message: String) { events += "error"; failures += reason }
        override fun showCancelled() { events += "cancelled" }
        override fun showInstalling() { events += "installing" }
    }

    @Test fun settingsStateUnmanagedShowsCheckRowAndNoInfoLine() {
        val s = updater().settingsState
        assertTrue(s.showCheckNow)
        assertNull(s.infoLine)
    }

    @Test fun settingsStateObtainiumHidesCheckRowAndShowsInfoLine() {
        val s = updater(label = "Obtainium").settingsState
        assertFalse(s.showCheckNow)
        assertEquals("Updates managed by Obtainium", s.infoLine)
        assertEquals("Obtainium", s.managerLabel)
    }

    @Test fun manualCheckStillWorksWhenManaged() {
        publish()
        val ui = Ui(onOffer = { it.later() })
        updater(label = "Obtainium").checkNow(ui)
        assertEquals(listOf("offer"), ui.events)
    }

    @Test fun nothingIsRequestedWhileAutoCheckIsOffByDefault() {
        publish()
        val ui = Ui()
        updater().checkIfDue(ui)
        assertTrue(ui.events.isEmpty())
        assertTrue(fetcher.requested.isEmpty())
    }

    @Test fun skipThisVersionHidesItFromTheDailyCheckOnly() {
        publish(); prefs.autoCheck = true
        val u = updater()
        u.checkIfDue(Ui(onOffer = { it.skipThisVersion() }))
        assertEquals(2L, prefs.skippedVersionCode)
        prefs.lastCheckMillis = 0
        val daily = Ui(); u.checkIfDue(daily)
        assertTrue(daily.events.isEmpty())
        val manual = Ui(onOffer = { it.later() }); u.checkNow(manual)
        assertEquals(listOf("offer"), manual.events)
    }

    @Test fun cancelHandleStopsDownloadAndReportsCancelled() {
        publish()
        lateinit var u: TwinportUpdater
        u = updater()
        val ui = Ui(onProgress = { assertTrue(u.isDownloading); u.cancelDownload() })
        u.checkNow(ui)
        assertEquals(listOf("offer", "progress", "cancelled"), ui.events)
        assertFalse(u.isDownloading)
        assertFalse(File(tmp.root, "twinport-update.apk").exists())
        // a new check is possible after the cancel
        val again = Ui(onOffer = { it.later() }); u.checkNow(again)
        assertEquals(listOf("offer"), again.events)
    }

    @Test fun cancelWithNothingRunningIsHarmless() {
        val u = updater()
        u.cancelDownload()
        assertFalse(u.isDownloading)
    }

    private fun failureOf(setup: () -> Unit, certs: CertSource = FakeCerts(setOf(series), setOf(series))): List<UpdateFailure> {
        publish(); setup()
        val ui = Ui()
        TwinportUpdater(config, prefs, null, fetcher, certs, null, tmp.root, { it() }, { it() }).checkNow(ui)
        return ui.failures
    }

    @Test fun networkFailureIsReportedAsNetwork() {
        assertEquals(listOf(UpdateFailure.NETWORK), failureOf({ fetcher.downloadError = java.io.IOException("connection reset") }))
    }

    @Test fun fullDiskIsReportedAsStorage() {
        assertEquals(listOf(UpdateFailure.STORAGE), failureOf({ fetcher.downloadError = java.io.IOException("write failed: ENOSPC (No space left on device)") }))
    }

    @Test fun damagedDownloadIsReportedAsVerifyFailed() {
        assertEquals(listOf(UpdateFailure.VERIFY_FAILED), failureOf({ fetcher.files["$base/twinport-app-2.0.apk"] = "pretend apk".toByteArray().also { it[0] = 0 } }))
    }

    @Test fun otherSignerIsReportedAsSignatureMismatch() {
        assertEquals(listOf(UpdateFailure.SIGNATURE_MISMATCH), failureOf({}, FakeCerts(setOf(series), setOf("8".repeat(64)))))
    }

    @Test fun everyDownloadReasonMapsToOneFailure() {
        val m = UpdateException.Reason.values().associateWith { UpdateException(it, "x").failure }
        assertEquals(UpdateFailure.NETWORK, m[UpdateException.Reason.NETWORK])
        assertEquals(UpdateFailure.STORAGE, m[UpdateException.Reason.STORAGE])
        assertEquals(UpdateFailure.VERIFY_FAILED, m[UpdateException.Reason.SIZE_MISMATCH])
        assertEquals(UpdateFailure.VERIFY_FAILED, m[UpdateException.Reason.SHA_MISMATCH])
        assertEquals(UpdateFailure.VERIFY_FAILED, m[UpdateException.Reason.CERT_UNREADABLE])
        assertEquals(UpdateFailure.SIGNATURE_MISMATCH, m[UpdateException.Reason.CERT_MISMATCH])
        assertEquals(UpdateFailure.SIGNATURE_MISMATCH, m[UpdateException.Reason.CERT_PIN_MISMATCH])
        assertEquals(UpdateFailure.OTHER, m[UpdateException.Reason.NOT_ALLOWED])
    }
}
