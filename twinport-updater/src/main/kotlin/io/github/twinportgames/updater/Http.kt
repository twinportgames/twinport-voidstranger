package io.github.twinportgames.updater

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Network seam, so checker and downloader can be tested without a network. */
interface Fetcher {
    @Throws(IOException::class) fun getText(url: String): String
    /** Writes the body to [dest]; [onProgress] gets (bytesDone, totalOrMinus1). */
    @Throws(IOException::class) fun download(url: String, dest: File, onProgress: (Long, Long) -> Unit)
}

/** Plain anonymous GET with the generic User-Agent `Twinport-Updater/<ver>`. No other identifiers, no token. */
class HttpUrlFetcher(private val config: UpdaterConfig) : Fetcher {
    override fun getText(url: String): String {
        val c = open(url, "application/vnd.github+json")
        try {
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }

    override fun download(url: String, dest: File, onProgress: (Long, Long) -> Unit) {
        val c = open(url, null)
        try {
            val total = c.contentLengthLong
            var done = 0L
            c.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        onProgress(done, total)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }

    private fun open(first: String, accept: String?): HttpURLConnection {
        var url = first
        repeat(6) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Twinport-Updater/$UPDATER_VERSION")
            if (accept != null) c.setRequestProperty("Accept", accept)
            val code = c.responseCode
            if (code in 300..399) {
                val next = URL(URL(url), c.getHeaderField("Location") ?: throw IOException("redirect without Location")).toString()
                c.disconnect()
                if (!UpdateUrls.isAllowedRedirect(config, next)) throw IOException("redirect to a disallowed host")
                url = next
            } else if (code == 200) {
                return c
            } else {
                c.disconnect()
                throw IOException("HTTP $code")
            }
        }
        throw IOException("too many redirects")
    }
}
