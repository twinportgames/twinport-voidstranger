package io.github.twinportgames.updater

/** What the user chose in the update dialog. The app's UI calls exactly one of these. */
interface UpdateChoices {
    fun update()
    fun later()
    fun skipThisVersion()
}

/**
 * Why a download or install failed, so the error screen can say something true. [SIGNATURE_MISMATCH] is not retryable:
 * the same release would fail again, so show BACK only.
 */
enum class UpdateFailure {
    /** Could not connect, or the connection dropped. Retry may help. */
    NETWORK,
    /** The file arrived damaged: size or SHA-256 differs, or it is not a readable package. Retry may help. */
    VERIFY_FAILED,
    /** The APK is signed by someone other than the installed app's key (or the pinned key). Never installed; no retry. */
    SIGNATURE_MISMATCH,
    /** The device has no space left for the download or the install. */
    STORAGE,
    /** Anything else (system installer refused, URL not allowed). */
    OTHER;

    companion object {
        /** True for the IOException a full disk throws (ENOSPC). */
        fun looksLikeFullDisk(e: Throwable): Boolean {
            var t: Throwable? = e
            while (t != null) {
                val m = t.message ?: ""
                if (m.contains("ENOSPC") || m.contains("No space left", ignoreCase = true)) return true
                t = t.cause
            }
            return false
        }
    }
}

/** Optional. Apps with no import flow (Sisyphus, Ay Caramba) leave [UpdateUi.reimport] null; nothing then waits on it. */
interface ReimportHandler {
    /** Called before an update that needs a re-import. Offer the save export (ADR 0006), then call [proceed]. */
    fun offerSaveExport(proceed: () -> Unit)
    /** Called on the first launcher screen after the update. Send the user to the app's own IMPORT flow. */
    fun onNeedsReimport()
}

/**
 * Each app implements this and draws everything in its own pixel UI kit (ADR 0012). All methods run on the main thread.
 * Only [showAvailable] is required; the rest default to no-ops.
 */
interface UpdateUi {
    /** The reimport hook, or null when the app has none. */
    val reimport: ReimportHandler? get() = null

    /** Draw the dialog: release notes ([UpdateOffer.notes]) and Update / Later / Skip this version. */
    fun showAvailable(offer: UpdateOffer, choices: UpdateChoices)

    /** Manual check only: nothing newer. */
    fun showUpToDate() {}
    /** Manual check only: the check failed or the update is unsupported on this device/updater. */
    fun showCheckProblem(result: CheckResult) {}
    /** Download progress; [total] is -1 when unknown. */
    fun showProgress(done: Long, total: Long) {}
    /** The user cancelled the download through [TwinportUpdater.cancelDownload]. The partial file is deleted; return to the previous screen. */
    fun showCancelled() {}
    /** Download, verification or install failed. The file has already been deleted. [reason] picks the words; [message] is for logs only. */
    fun showError(reason: UpdateFailure, message: String) {}
    /** "Install unknown apps" is off. Explain, then run [openSettings] when the user agrees. The user grants it; never automate it. */
    fun showNeedsInstallPermission(openSettings: () -> Unit) {}
    /** The APK is verified and handed to the system installer. */
    fun showInstalling() {}
}

/**
 * What the app's Settings page draws for the updater (P9, provisional). When a known update manager installed the app
 * ([showCheckNow] false) the manual-check row is hidden and [infoLine] ("Updates managed by Obtainium") is shown instead.
 * The auto-check row stays either way, so the user can still switch the in-app updater on.
 */
data class UpdaterSettingsState(val showCheckNow: Boolean, val infoLine: String?, val managerLabel: String?)
