package io.github.twinportgames.voidstranger

import android.content.Context
import android.net.Uri
import io.github.twinportgames.voidstranger.data.SaveArchive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Save export and import through the system file picker (ADR 0006). */
object SaveTransfer {
    fun suggestedName(): String = "voidstranger-saves-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".zip"

    /** Returns the number of files written. */
    fun export(context: Context, paths: AppPaths, uri: Uri): Int {
        paths.savesDir.mkdirs()
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Cannot write to the chosen file")
        return out.use { SaveArchive.export(paths.savesDir, it) }
    }

    /** Replaces the saves with the zip's content; the old saves are kept as saves.previous. Returns the number of files read. */
    fun import(context: Context, paths: AppPaths, uri: Uri): Int {
        val input = context.contentResolver.openInputStream(uri) ?: error("Cannot read the chosen file")
        return input.use { SaveArchive.import(it, paths.savesDir) }
    }
}
