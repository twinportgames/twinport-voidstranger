package io.github.twinportgames.voidstranger

/**
 * The launcher's status messages. The first line is all the main screen has room for ([Screens.STATUS_W]); the companion shows every line.
 * So each message leads with a short line that fits whole, and the detail goes on the lines after it.
 */
object LauncherStatus {
    const val READING = "READING THE SOURCE..."
    const val IMPORT_CANCELLED = "IMPORT CANCELLED.\nTHE FILES WERE REMOVED; SAVES WERE KEPT."
    const val REMOVED = "GAME DATA REMOVED.\nSAVES WERE KEPT."
    const val PROBLEMS = "PROBLEMS"
    const val IMPORT_FAILED = "IMPORT FAILED"

    fun copying(name: String, n: Int, of: Int, doneMb: Long, totalMb: Long) = "COPYING FILE $n OF $of\n${name.uppercase()}: $doneMb OF $totalMb MB"
    fun checking(name: String) = "CHECKING FILES...\n${name.uppercase()}"
    fun verified(files: Int) = "ALL $files FILES MATCH.\nSIZE AND MD5 CHECKED."
    fun importDone(files: Int, onSd: Boolean) = "IMPORT DONE: $files FILES OK.\nCOPIED AND VERIFIED (SIZE + MD5) ON ${if (onSd) "THE SD CARD" else "INTERNAL STORAGE"}."
    fun exported(files: Int) = "EXPORTED $files SAVE FILES."
    fun imported(files: Int) = "IMPORTED $files SAVE FILES.\nTHE OLD SAVES WERE KEPT AS SAVES.PREVIOUS."
}
