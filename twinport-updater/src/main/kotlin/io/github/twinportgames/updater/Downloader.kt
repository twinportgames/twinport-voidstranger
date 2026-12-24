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
    enum class Reason { NETWORK, STORAGE, SIZE_MISMATCH, SHA_MISMATCH, CERT_UNREADABLE, CERT_MISMATCH, CERT_PIN_MISMATCH, NOT_ALLOWED, CANCELLED }

    /** What the app's error screen says (one plain sentence per value). */
    val failure: UpdateFailure get() = when (reason) {
        Reason.NETWORK -> UpdateFailure.NETWORK
        Reason.STORAGE -> UpdateFailure.STORAGE
        Reason.SIZE_MISMATCH, Reason.SHA_MISMATCH, Reason.CERT_UNREADABLE -> UpdateFailure.VERIFY_FAILED
        Reason.CERT_MISMATCH, Reason.CERT_PIN_MISMATCH -> UpdateFailure.SIGNATURE_MISMATCH
        Reason.NOT_ALLOWED, Reason.CANCELLED -> UpdateFailure.OTHER
    }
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

/** Handle for stopping an in-progress download (P10). Thread-safe. */
class CancelToken {
    @Volatile var cancelled = false
        private set
    fun cancel() { cancelled = true }
}

private class CancelledIOException : IOException("cancelled")

class UpdateDownloader(
    private val config: UpdaterConfig,
    private val fetcher: Fetcher,
    private val certs: CertSource,
) {
    /**
     * Downloads the offer's APK to [dest] and verifies it. [cancel] stops it at the next chunk (reason CANCELLED). On ANY failure [dest] is deleted and an [UpdateException] thrown.
     * Returns [dest] only for an APK whose SHA-256 matches and whose signer equals the installed app's (and the pin, if set).
     */
    fun download(offer: UpdateOffer, dest: File, cancel: CancelToken = CancelToken(), onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        try {
            if (cancel.cancelled) throw UpdateException(UpdateException.Reason.CANCELLED, "cancelled")
            if (!UpdateUrls.isOwnAsset(config, offer.apk.url)) throw UpdateException(UpdateException.Reason.NOT_ALLOWED, "asset URL not allowed")
            dest.parentFile?.mkdirs()
            dest.delete()
            try {
                fetcher.download(offer.apk.url, dest) { d, t ->
                    onProgress(d, t)
                    if (cancel.cancelled) throw CancelledIOException()
                }
            } catch (e: CancelledIOException) {
                throw UpdateException(UpdateException.Reason.CANCELLED, "cancelled", e)
            } catch (e: IOException) {
                if (UpdateFailure.looksLikeFullDisk(e)) throw UpdateException(UpdateException.Reason.STORAGE, "not enough space: ${e.message}", e)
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
