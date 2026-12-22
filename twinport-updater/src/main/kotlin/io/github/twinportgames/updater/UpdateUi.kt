package io.github.twinportgames.updater

/** What the user chose in the update dialog. The app's UI calls exactly one of these. */
interface UpdateChoices {
    fun update()
    fun later()
    fun skipThisVersion()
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
    /** Download, verification or install failed. The file has already been deleted. */
    fun showError(message: String) {}
    /** "Install unknown apps" is off. Explain, then run [openSettings] when the user agrees. The user grants it; never automate it. */
    fun showNeedsInstallPermission(openSettings: () -> Unit) {}
    /** The APK is verified and handed to the system installer. */
    fun showInstalling() {}
}
