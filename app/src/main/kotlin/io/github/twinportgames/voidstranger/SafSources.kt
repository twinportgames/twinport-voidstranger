package io.github.twinportgames.voidstranger

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import io.github.twinportgames.voidstranger.data.ImportSource
import io.github.twinportgames.voidstranger.data.SourceFile
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** A folder the user picked with the system file picker (SAF tree). Lists the top level and one level of subfolders. */
class SafTreeSource(private val context: Context, private val tree: Uri) : ImportSource {
    private val resolver: ContentResolver = context.contentResolver
    override val label = "folder"

    override fun list(): List<SourceFile> {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        val out = ArrayList<SourceFile>()
        fun walk(docId: String, prefix: String, depth: Int) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0); val name = c.getString(1) ?: continue; val mime = c.getString(2)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        // a Steam install keeps a huge steamapps tree; the game files are never in there
                        if (depth < 1 && !name.equals("steamapps", ignoreCase = true)) walk(id, "$prefix$name/", depth + 1)
                    } else out += SourceFile("$prefix$name", if (c.isNull(3)) -1 else c.getLong(3), id)
                }
            }
        }
        walk(rootId, "", 0)
        return out
    }

    override fun open(file: SourceFile): InputStream =
        resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, file.handle as String)) ?: error("Cannot open ${file.path}")
}

/**
 * A zip the user picked. Zip needs random access, so the file descriptor is read through /proc/self/fd (no copy of the
 * whole archive); if that is not possible the zip is copied to the cache folder first.
 */
class SafZipSource(private val context: Context, private val uri: Uri) : ImportSource, AutoCloseable {
    override val label = "zip"
    private var pfd: ParcelFileDescriptor? = null
    private var tempCopy: File? = null
    private val zip: ZipFile = openZip()

    private fun openZip(): ZipFile {
        val d = context.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open the zip")
        pfd = d
        try { return ZipFile(File("/proc/self/fd/${d.fd}")) } catch (e: Exception) { /* fall back to a temporary copy */ }
        val copy = File(context.cacheDir, "import.zip").also { tempCopy = it }
        context.contentResolver.openInputStream(uri)!!.use { i -> copy.outputStream().use { i.copyTo(it) } }
        return ZipFile(copy)
    }

    override fun list(): List<SourceFile> = zip.entries().asSequence().filter { !it.isDirectory }.map { SourceFile(it.name, it.size, it) }.toList()
    override fun open(file: SourceFile): InputStream = zip.getInputStream(file.handle as ZipEntry)
    override fun close() { zip.close(); pfd?.close(); tempCopy?.delete() }
}
