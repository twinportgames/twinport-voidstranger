package io.github.twinportgames.voidstranger.data

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Save export and import (ADR 0006): the whole saves folder as one zip, so a reinstall or a new device can carry it over. */
object SaveArchive {
    const val MARKER = "twinport-voidstranger-saves-v1"

    /** Writes every file under [savesDir] into [out]. Returns the number of files written. */
    fun export(savesDir: File, out: OutputStream): Int {
        var count = 0
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(MARKER)); zip.closeEntry()
            savesDir.walkTopDown().filter { it.isFile }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.relativeTo(savesDir).path.replace(File.separatorChar, '/')))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                count++
            }
        }
        return count
    }

    class BadArchiveException(message: String) : Exception(message)

    /**
     * Replaces [savesDir] with the zip's content. The old folder is kept as "<name>.previous" (one generation), so a wrong
     * import can be undone by hand. Entries that would land outside the folder are rejected.
     */
    fun import(input: InputStream, savesDir: File): Int {
        val staging = File(savesDir.parentFile, savesDir.name + ".incoming")
        staging.deleteRecursively(); staging.mkdirs()
        var count = 0
        var marker = false
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.name == MARKER) { marker = true; continue }
                    if (e.isDirectory) continue
                    val target = File(staging, e.name).canonicalFile
                    if (!target.path.startsWith(staging.canonicalPath + File.separator)) throw BadArchiveException("Unsafe path in archive: ${e.name}")
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                    count++
                }
            }
            if (!marker) throw BadArchiveException("This is not a Void Stranger save export.")
            if (count == 0) throw BadArchiveException("The archive holds no save files.")
            val previous = File(savesDir.parentFile, savesDir.name + ".previous")
            previous.deleteRecursively()
            if (savesDir.exists() && !savesDir.renameTo(previous)) throw BadArchiveException("Could not set the current saves aside.")
            if (!staging.renameTo(savesDir)) throw BadArchiveException("Could not put the imported saves in place.")
            return count
        } finally {
            staging.deleteRecursively()
        }
    }
}
