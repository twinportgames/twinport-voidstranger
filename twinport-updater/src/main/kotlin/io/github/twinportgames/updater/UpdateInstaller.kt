package io.github.twinportgames.updater

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.io.File

/** Installs a verified APK through the PackageInstaller session API. */
class UpdateInstaller(context: Context) {
    private val app = context.applicationContext

    /** False until the user allows "install unknown apps" for this app. We never grant it for them. */
    fun canInstall(): Boolean = app.packageManager.canRequestPackageInstalls()

    /** Opens the system screen where the user grants it. The app calls this after explaining why. */
    fun openPermissionSettings() {
        app.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** [onResult] gets (success, message, failure). [failure] is STORAGE when the device is full, else OTHER; null on success. On success the process is normally replaced by the new version. */
    fun install(apk: File, onResult: (Boolean, String?, UpdateFailure?) -> Unit) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(app.packageName)
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        val action = "${app.packageName}.twinport.UPDATE_STATUS"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                        else i.getParcelableExtra(Intent.EXTRA_INTENT)
                        confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(app::startActivity)
                    }
                    PackageInstaller.STATUS_SUCCESS -> { app.unregisterReceiver(this); onResult(true, null, null) }
                    else -> {
                        app.unregisterReceiver(this)
                        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                        val failure = if (status == PackageInstaller.STATUS_FAILURE_STORAGE) UpdateFailure.STORAGE else UpdateFailure.OTHER
                        onResult(false, i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), failure)
                    }
                }
            }
        }
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receiver, filter)
        try {
            installer.openSession(id).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("update.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val pi = PendingIntent.getBroadcast(
                    app, id, Intent(action).setPackage(app.packageName), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            runCatching { app.unregisterReceiver(receiver) }
            runCatching { installer.abandonSession(id) }
            onResult(false, e.message, if (UpdateFailure.looksLikeFullDisk(e)) UpdateFailure.STORAGE else UpdateFailure.OTHER)
        }
    }
}
