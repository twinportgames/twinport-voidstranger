package io.github.twinportgames.voidstranger

import android.content.Context
import android.os.Environment
import io.github.twinportgames.voidstranger.data.InstallManifest
import io.github.twinportgames.voidstranger.data.StorageChoice
import io.github.twinportgames.voidstranger.data.StorageChooser
import java.io.File

/** Where things live. Saves, logs, the manifest and notes stay internal; only the bulky game data may go to the SD card. */
class AppPaths(private val context: Context) {
    val savesDir = File(context.filesDir, "saves")
    /** The save slot folder the runner writes into (the overlay filesystem's write side). */
    val activeSlotDir = File(savesDir, "slot1")
    val logFile = File(File(context.filesDir, "logs"), "latest.log")
    val notesDir = File(context.filesDir, "notes")
    private val manifestFile = File(context.filesDir, "install.json")

    fun externalDirs(): List<File?> = context.getExternalFilesDirs(null).toList()

    /** Decides where a game install of [needed] bytes goes: the SD card's app folder when there is one, else internal. */
    fun chooseStorage(needed: Long): StorageChoice {
        val c = StorageChooser.choose(
            externalDirs(), context.filesDir, needed, { it.usableSpace },
            { try { Environment.isExternalStorageRemovable(it) } catch (e: Exception) { false } },
        )
        return StorageChoice(File(c.dir, "game"), c.onSd)
    }

    /** Folders where a debug build looks for a staged install (see LauncherActivity), SD card first. */
    fun stagingDirs(): List<File> = externalDirs().drop(1).filterNotNull().map { File(it, "staging") } + File(context.filesDir, "staging")

    fun readManifest(): InstallManifest? = manifestFile.takeIf { it.isFile }?.let { InstallManifest.fromJson(it.readText()) }

    fun writeManifest(m: InstallManifest) {
        val tmp = File(manifestFile.path + ".tmp")
        tmp.writeText(m.toJson())
        tmp.renameTo(manifestFile)
    }

    fun deleteManifest() { manifestFile.delete() }
}
