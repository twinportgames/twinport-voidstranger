package io.github.twinportgames.updater

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.io.File
import java.security.MessageDigest

/** Reads signer fingerprints with `GET_SIGNING_CERTIFICATES` (installed app and downloaded APK alike). */
class PackageManagerCertSource(private val context: Context) : CertSource {
    override fun installedSigners(): Set<String> =
        try {
            fingerprints(context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES))
        } catch (e: PackageManager.NameNotFoundException) {
            emptySet()
        }

    override fun apkSigners(apk: File): Set<String> =
        context.packageManager.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            ?.let(::fingerprints) ?: emptySet()

    private fun fingerprints(info: PackageInfo): Set<String> {
        val si = info.signingInfo ?: return emptySet()
        val sigs = if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory.takeLast(1).toTypedArray()
        return sigs.map { s ->
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}

class PackageManagerInstallSource(private val context: Context) : InstallSourceReader {
    override fun installer(): String? = try {
        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}
