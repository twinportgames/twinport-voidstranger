package io.github.twinportgames.updater

/** Where the app was installed from, abstracted so it can be tested. */
interface InstallSourceReader {
    /** `installingPackageName`, or null when unknown (adb, sideload from a file manager, etc.). */
    fun installer(): String?
}

/** Known update managers (installer package -> label shown to the user). They update the app themselves (ADR 0021 amendment). */
object InstallSource {
    val DEFAULT_MANAGERS: Map<String, String> = mapOf(
        "dev.imranr.obtainium" to "Obtainium",
        "dev.imranr.obtainium.fdroid" to "Obtainium",
        "io.github.kalasyan.recompa" to "Recompa",
    )

    /** The manager's label if [reader]'s installer is in [known], else null. */
    fun managerLabel(reader: InstallSourceReader, known: Map<String, String> = DEFAULT_MANAGERS): String? =
        reader.installer()?.let { known[it] }
}
