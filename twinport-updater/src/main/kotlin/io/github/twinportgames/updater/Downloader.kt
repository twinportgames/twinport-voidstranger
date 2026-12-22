package io.github.twinportgames.updater

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Source of signing-certificate fingerprints (lowercase hex SHA-256), abstracted so verification is testable. */
interface CertSource {
    /** Signers of the installed app (the series key). */
    fun installedSigners(): Set<String>
    /** Signers of the APK file, or empty when it cannot be read as a package. */
    fun apkSigners(apk: File): Set<String>
}

class UpdateException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason { NETWORK, SIZE_MISMATCH, SHA_MISMATCH, CERT_UNREADABLE, CERT_MISMATCH, CERT_PIN_MISMATCH, NOT_ALLOWED }
}

object Sha256 {
    fun of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

class UpdateDownloader(
    private val config: UpdaterConfig,
    private val fetcher: Fetcher,
    private val certs: CertSource,
) {
    /**
     * Downloads the offer's APK to [dest] and verifies it. On ANY failure [dest] is deleted and an [UpdateException] thrown.
     * Returns [dest] only for an APK whose SHA-256 matches and whose signer equals the installed app's (and the pin, if set).
     */
    fun download(offer: UpdateOffer, dest: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        try {
            if (!UpdateUrls.isOwnAsset(config, offer.apk.url)) throw UpdateException(UpdateException.Reason.NOT_ALLOWED, "asset URL not allowed")
            dest.parentFile?.mkdirs()
            dest.delete()
            try {
                fetcher.download(offer.apk.url, dest, onProgress)
            } catch (e: IOException) {
                throw UpdateException(UpdateException.Reason.NETWORK, "download failed: ${e.message}", e)
            }
            if (offer.apk.size > 0 && dest.length() != offer.apk.size) {
                throw UpdateException(UpdateException.Reason.SIZE_MISMATCH, "size ${dest.length()} != ${offer.apk.size}")
            }
            verify(dest, offer.sha256)
            return dest
        } catch (e: Throwable) {
            dest.delete()
            throw e
        }
    }

    /** Verification alone (also used by tests). Throws [UpdateException]; does not delete. */
    fun verify(apk: File, expectedSha256: String) {
        val actual = Sha256.of(apk)
        if (!actual.equals(expectedSha256, ignoreCase = true)) {
            throw UpdateException(UpdateException.Reason.SHA_MISMATCH, "SHA-256 mismatch")
        }
        val signers = certs.apkSigners(apk)
        if (signers.isEmpty()) throw UpdateException(UpdateException.Reason.CERT_UNREADABLE, "cannot read the APK's signing certificate")
        val installed = certs.installedSigners()
        if (installed.isEmpty() || signers != installed) {
            throw UpdateException(UpdateException.Reason.CERT_MISMATCH, "signing certificate differs from the installed app's")
        }
        val pin = config.expectedCertSha256?.lowercase()
        if (pin != null && signers != setOf(pin)) {
            throw UpdateException(UpdateException.Reason.CERT_PIN_MISMATCH, "signing certificate differs from the pinned certificate")
        }
    }
}
