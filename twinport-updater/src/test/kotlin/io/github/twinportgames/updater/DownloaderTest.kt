package io.github.twinportgames.updater

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class DownloaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private val repo = "o/r-app"
    private val url = "https://github.com/$repo/releases/download/v2/r-app-2.0.apk"
    private val bytes = "pretend apk".toByteArray()
    private val goodSha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val series = "5".repeat(64)
    private val fetcher = FakeFetcher().also { it.files[url] = bytes }

    private fun offer(sha: String = goodSha, size: Long = bytes.size.toLong()) = UpdateOffer(
        ReleaseInfo("v2", "", "", false, false, "", emptyList()), UpdateManifest(2, 1, false, null),
        ReleaseAsset("r-app-2.0.apk", url, size), sha,
    )

    private fun dl(certs: FakeCerts, pin: String? = null) = UpdateDownloader(UpdaterConfig(repo, 1, 34, expectedCertSha256 = pin), fetcher, certs)
    private fun dest() = File(tmp.root, "cache/update.apk")

    private fun fails(reason: UpdateException.Reason, d: UpdateDownloader, o: UpdateOffer) {
        val e = assertThrows(UpdateException::class.java) { d.download(o, dest()) }
        assertEquals(reason, e.reason)
        assertFalse("file must be deleted", dest().exists())
    }

    @Test fun goodDownloadVerifies() {
        var last = 0L
        val f = dl(FakeCerts(setOf(series), setOf(series))).download(offer(), dest()) { d, _ -> last = d }
        assertTrue(f.exists())
        assertEquals(bytes.size.toLong(), last)
    }

    @Test fun shaMismatchRejected() = fails(UpdateException.Reason.SHA_MISMATCH, dl(FakeCerts(setOf(series), setOf(series))), offer(sha = "0".repeat(64)))

    @Test fun shaCaseInsensitive() {
        dl(FakeCerts(setOf(series), setOf(series))).download(offer(sha = goodSha.uppercase()), dest())
    }

    @Test fun certMismatchRejected() = fails(UpdateException.Reason.CERT_MISMATCH, dl(FakeCerts(setOf(series), setOf("9".repeat(64)))), offer())

    @Test fun certUnreadableRejected() = fails(UpdateException.Reason.CERT_UNREADABLE, dl(FakeCerts(setOf(series), emptySet())), offer())

    @Test fun noInstalledCertRejected() = fails(UpdateException.Reason.CERT_MISMATCH, dl(FakeCerts(emptySet(), setOf(series))), offer())

    @Test fun extraSignerRejected() = fails(UpdateException.Reason.CERT_MISMATCH, dl(FakeCerts(setOf(series), setOf(series, "8".repeat(64)))), offer())

    @Test fun pinMustMatchToo() {
        dl(FakeCerts(setOf(series), setOf(series)), pin = series.uppercase()).download(offer(), dest())
        // installed == apk, but both differ from the pin
        fails(UpdateException.Reason.CERT_PIN_MISMATCH, dl(FakeCerts(setOf("7".repeat(64)), setOf("7".repeat(64))), pin = series), offer())
    }

    @Test fun sizeMismatchRejected() = fails(UpdateException.Reason.SIZE_MISMATCH, dl(FakeCerts(setOf(series), setOf(series))), offer(size = 3))

    @Test fun networkFailureCleansUp() {
        fetcher.files.clear()
        fails(UpdateException.Reason.NETWORK, dl(FakeCerts(setOf(series), setOf(series))), offer())
    }

    @Test fun fullDiskIsStorageNotNetwork() {
        fetcher.downloadError = java.io.IOException("write failed: ENOSPC (No space left on device)")
        fails(UpdateException.Reason.STORAGE, dl(FakeCerts(setOf(series), setOf(series))), offer())
    }

    @Test fun foreignUrlRejectedBeforeDownload() {
        val o = offer().copy(apk = ReleaseAsset("x.apk", "https://example.com/x.apk", 1))
        fails(UpdateException.Reason.NOT_ALLOWED, dl(FakeCerts(setOf(series), setOf(series))), o)
        assertTrue(fetcher.requested.isEmpty())
    }
}

class DownloaderCancelTest {
    @get:Rule val tmp = TemporaryFolder()
    private val repo = "o/r-app"
    private val url = "https://github.com/$repo/releases/download/v2/r-app-2.0.apk"
    private val bytes = "pretend apk".toByteArray()
    private val fetcher = FakeFetcher().also { it.files[url] = bytes }
    private val offer = UpdateOffer(
        ReleaseInfo("v2", "", "", false, false, "", emptyList()), UpdateManifest(2, 1, false, null),
        ReleaseAsset("r-app-2.0.apk", url, bytes.size.toLong()), "0".repeat(64),
    )
    private val series = "5".repeat(64)
    private val dl = UpdateDownloader(UpdaterConfig(repo, 1, 34), fetcher, FakeCerts(setOf(series), setOf(series)))
    private fun dest() = File(tmp.root, "cache/update.apk")

    @Test fun cancelDuringDownloadDeletesPartialFile() {
        val token = CancelToken()
        val e = assertThrows(UpdateException::class.java) { dl.download(offer, dest(), token) { _, _ -> token.cancel() } }
        assertEquals(UpdateException.Reason.CANCELLED, e.reason)
        assertFalse(dest().exists())
    }

    @Test fun cancelBeforeStartDownloadsNothing() {
        val token = CancelToken().also { it.cancel() }
        val e = assertThrows(UpdateException::class.java) { dl.download(offer, dest(), token) }
        assertEquals(UpdateException.Reason.CANCELLED, e.reason)
        assertTrue(fetcher.requested.isEmpty())
    }
}
