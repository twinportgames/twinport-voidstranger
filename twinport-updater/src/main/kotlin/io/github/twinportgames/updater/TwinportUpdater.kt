package io.github.twinportgames.updater

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Entry point. Call [checkIfDue] from the launcher screen's onResume, and [checkNow] from the manual button.
 * NEVER call either while a game session is running (ADR 0021).
 *
 * Settings rows bind to [prefs] (`autoCheck`, `includeTestBuilds`) and use the string resources
 * `twinport_updater_auto_check`, `twinport_updater_include_test_builds`, `twinport_updater_check_now`, and
 * [managedByText] when [managerLabel] is not null.
 */
class TwinportUpdater internal constructor(
    private val config: UpdaterConfig,
    val prefs: UpdatePrefs,
    /** Label of the update manager that installed the app (e.g. "Obtainium"), or null. */
    val managerLabel: String?,
    private val fetcher: Fetcher,
    certs: CertSource,
    private val installer: UpdateInstaller?,
    private val cacheDir: File,
    private val post: (() -> Unit) -> Unit,
    private val background: (() -> Unit) -> Unit,
    private val managedFormat: String = "Updates managed by %s",
) {
    private val busy = AtomicBoolean(false)
    private val checker = UpdateChecker(config, prefs, fetcher)
    private val downloader = UpdateDownloader(config, fetcher, certs)

    /** "Updates managed by Obtainium", for the Settings row, or null when no manager installed the app. */
    val managedByText: String? get() = managerLabel?.let { managedFormat.format(it) }

    /** What Settings shows: the manual-check row, or the manager info line instead of it (P9). Detection is [managerLabel]. */
    val settingsState: UpdaterSettingsState get() = UpdaterSettingsState(managerLabel == null, managedByText, managerLabel)

    @Volatile private var cancelToken: CancelToken? = null

    /** True from the start of the download until it ends, fails or is cancelled. */
    val isDownloading: Boolean get() = cancelToken != null

    /** Stops the download in progress (P10), if any. [UpdateUi.showCancelled] follows. */
    fun cancelDownload() { cancelToken?.cancel() }

    /** Daily-throttled check that honours the off switch and skip-version. Silent on every problem. */
    fun checkIfDue(ui: UpdateUi) = run(ui, automatic = true)

    /** Manual "Check for updates now": ignores the throttle, the off switch and skip-version. */
    fun checkNow(ui: UpdateUi) = run(ui, automatic = false)

    private fun run(ui: UpdateUi, automatic: Boolean) {
        deliverPendingReimport(ui)
        if (!busy.compareAndSet(false, true)) return
        background {
            val result = try { checker.check(automatic) } catch (t: Throwable) { CheckResult.Failed(t) }
            post {
                when (result) {
                    is CheckResult.Available -> offer(ui, result.offer)
                    is CheckResult.UpToDate -> { busy.set(false); if (!automatic) ui.showUpToDate() }
                    is CheckResult.Skipped, CheckResult.Disabled, CheckResult.Throttled -> busy.set(false)
                    is CheckResult.Unsupported, is CheckResult.Failed -> { busy.set(false); if (!automatic) ui.showCheckProblem(result) }
                }
            }
        }
    }

    private fun offer(ui: UpdateUi, offer: UpdateOffer) {
        ui.showAvailable(offer, object : UpdateChoices {
            override fun update() {
                val handler = ui.reimport
                if (offer.needsReimport && handler != null) handler.offerSaveExport { start(ui, offer) } else start(ui, offer)
            }
            override fun later() { busy.set(false) }
            override fun skipThisVersion() { prefs.skippedVersionCode = offer.versionCode; busy.set(false) }
        })
    }

    private fun start(ui: UpdateUi, offer: UpdateOffer) {
        val inst = installer
        if (inst != null && !inst.canInstall()) {
            busy.set(false)
            ui.showNeedsInstallPermission { inst.openPermissionSettings() }
            return
        }
        val token = CancelToken()
        cancelToken = token
        background {
            val apk = File(cacheDir, "twinport-update.apk")
            try {
                downloader.download(offer, apk, token) { d, t -> post { if (!token.cancelled) ui.showProgress(d, t) } }
            } catch (e: UpdateException) {
                post {
                    cancelToken = null; busy.set(false)
                    if (e.reason == UpdateException.Reason.CANCELLED) ui.showCancelled() else ui.showError(e.failure, e.message ?: e.reason.name)
                }
                return@background
            }
            post { cancelToken = null }
            post {
                if (offer.needsReimport) prefs.pendingReimportCode = offer.versionCode
                ui.showInstalling()
                inst?.install(apk) { ok, msg, failure ->
                    post {
                        busy.set(false)
                        if (!ok) { prefs.pendingReimportCode = 0; apk.delete(); ui.showError(failure ?: UpdateFailure.OTHER, msg ?: "install failed") }
                    }
                }
            }
        }
    }

    /** After an update that needed a re-import, tells the app's handler once the new version is running. */
    private fun deliverPendingReimport(ui: UpdateUi) {
        val code = prefs.pendingReimportCode
        if (code <= 0 || config.installedVersionCode < code) return
        prefs.pendingReimportCode = 0
        ui.reimport?.onNeedsReimport()
    }

    companion object {
        /**
         * [apiBase] is honoured only when the app is debuggable. [knownManagers] maps installer package -> label.
         */
        fun create(
            context: Context,
            repo: String,
            expectedCertSha256: String? = null,
            apiBase: String? = null,
            knownManagers: Map<String, String> = InstallSource.DEFAULT_MANAGERS,
        ): TwinportUpdater {
            val app = context.applicationContext
            val code = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
            val debuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            val config = UpdaterConfig(repo, code, Build.VERSION.SDK_INT, expectedCertSha256, apiBase, debuggable)
            val label = InstallSource.managerLabel(PackageManagerInstallSource(app), knownManagers)
            val main = Handler(Looper.getMainLooper())
            val pool = Executors.newSingleThreadExecutor { Thread(it, "twinport-updater").apply { isDaemon = true } }
            return TwinportUpdater(
                config, UpdatePrefs(SharedPrefsStore(app)), label,
                HttpUrlFetcher(config), PackageManagerCertSource(app), UpdateInstaller(app), app.cacheDir,
                { main.post(it) }, { pool.execute(it) }, app.getString(R.string.twinport_updater_managed_by),
            )
        }
    }
}
