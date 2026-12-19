package io.github.twinportgames.core

import java.io.File

/**
 * App-private notebook storage for one game: `notebook.json` plus `<pageId>.snap.png` and
 * `<pageId>.ink.png` layers, all in one folder. Plain file IO so it runs in JUnit.
 */
object NotebookStore {
    const val JSON_NAME = "notebook.json"
    private val LEGACY = Regex("""level_(\d+)\.png""")
    private val LAYER = Regex(""".+\.(snap|ink)\.png""")

    /**
     * Loads the notebook in [dir] and migrates old per-level `level_N.png` notepad files into pages.
     * A corrupt `notebook.json` is kept as `notebook.json.bad` and replaced by an empty notebook.
     */
    fun load(dir: File, newId: () -> String = { java.util.UUID.randomUUID().toString().take(8) }): Notebook {
        val f = File(dir, JSON_NAME)
        var nb = Notebook(newId)
        if (f.isFile) {
            try { nb = Notebook.fromJson(f.readText(), newId) }
            catch (e: Exception) { f.renameTo(File(dir, "$JSON_NAME.bad")) }
        }
        if (migrateLegacy(dir, nb) > 0) write(dir, nb.toJson().toString(), nb.referencedFiles())
        return nb
    }

    /**
     * Turns each `level_N.png` into a page tagged "LEVEL N" (level 0, the title screen, gets no tag),
     * in level order after any existing pages. The PNG becomes the page's ink layer. Returns the count.
     */
    fun migrateLegacy(dir: File, nb: Notebook): Int {
        val files = dir.listFiles().orEmpty()
            .mapNotNull { f -> LEGACY.matchEntire(f.name)?.let { f to it.groupValues[1].toInt() } }
            .sortedBy { it.second }
        var count = 0
        for ((file, n) in files) {
            val p = NotebookPage(nb.newPageId(), if (n > 0) "LEVEL $n" else null, file.lastModified())
            val dest = File(dir, p.inkFile)
            if (!file.renameTo(dest)) { file.copyTo(dest, overwrite = true); file.delete() }
            p.hasInkBase = true
            nb.pages.add(p)
            count++
        }
        return count
    }

    /** Atomically writes [json], then deletes layer PNGs not in [referenced]. */
    fun write(dir: File, json: String, referenced: Set<String>) {
        dir.mkdirs()
        val tmp = File(dir, "$JSON_NAME.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(File(dir, JSON_NAME))) { File(dir, JSON_NAME).delete(); tmp.renameTo(File(dir, JSON_NAME)) }
        dir.listFiles().orEmpty().forEach { if (LAYER.matches(it.name) && it.name !in referenced) it.delete() }
    }
}
