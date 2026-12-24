package io.github.twinportgames.updater

import java.io.File
import java.io.IOException

class FakeFetcher : Fetcher {
    val texts = HashMap<String, String>()
    val files = HashMap<String, ByteArray>()
    val requested = ArrayList<String>()
    /** When set, [download] throws it after the request is recorded. */
    var downloadError: IOException? = null
    override fun getText(url: String): String {
        requested += url
        return texts[url] ?: throw IOException("HTTP 404 $url")
    }
    override fun download(url: String, dest: File, onProgress: (Long, Long) -> Unit) {
        requested += url
        downloadError?.let { throw it }
        val b = files[url] ?: throw IOException("HTTP 404 $url")
        dest.writeBytes(b)
        onProgress(b.size.toLong(), b.size.toLong())
    }
}

class FakeCerts(var installed: Set<String>, var apk: Set<String>) : CertSource {
    override fun installedSigners() = installed
    override fun apkSigners(apk: File) = this.apk
}

class FakeInstallSource(private val pkg: String?) : InstallSourceReader {
    override fun installer() = pkg
}

class Clock(var now: Long = 1_000_000_000L) : () -> Long {
    override fun invoke() = now
}
