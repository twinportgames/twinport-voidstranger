package io.github.twinportgames.voidstranger.data

import org.json.JSONArray
import org.json.JSONObject

/** One file of the user's game install as read from an import source. [size] is -1 when the source cannot say. */
data class SourceFile(val path: String, val size: Long, val handle: Any? = null) {
    val name: String get() = path.substringAfterLast('/')
    val parent: String get() = if ('/' in path) path.substringBeforeLast('/') else ""
}

/** The files that matter for one import, chosen from everything the source listed. */
data class ImportPlan(val files: List<SourceFile>, val missing: List<String>) {
    val ok: Boolean get() = missing.isEmpty()
    val totalBytes: Long get() = files.sumOf { it.size.coerceAtLeast(0) }
}

/**
 * Which files of a Void Stranger install the app needs: the five of the target build (ADR 0005). Whether their contents are that build is
 * [PinnedBuild]'s question; the app warns about a mismatch and never blocks on it.
 * Anything else sitting next to data.win that is not a Windows binary is copied too (other runtime files).
 */
object GameFiles {
    const val DATA_WIN = "data.win"
    val REQUIRED = listOf("data.win", "audiogroup1.dat", "audiogroup2.dat", "voidstranger_data.csv", "options.ini")
    private val EXCLUDED_EXTENSIONS = setOf("exe", "dll", "dylib", "so", "bat", "sh", "cmd", "msi", "lnk")

    /** Picks the folder holding data.win (the shallowest one) and the files in it. Required names match case-insensitively. */
    fun plan(listed: List<SourceFile>): ImportPlan {
        val dataWin = listed.filter { it.name.equals(DATA_WIN, ignoreCase = true) }.minByOrNull { it.path.count { c -> c == '/' } }
            ?: return ImportPlan(emptyList(), REQUIRED)
        val folder = dataWin.parent
        val inFolder = listed.filter { it.parent == folder }
        val chosen = inFolder.filter { f ->
            val ext = f.name.substringAfterLast('.', "").lowercase()
            ext !in EXCLUDED_EXTENSIONS && !f.name.startsWith(".")
        }
        val names = chosen.map { it.name.lowercase() }.toSet()
        val missing = REQUIRED.filter { it !in names }
        return ImportPlan(chosen.sortedBy { it.name.lowercase() }, missing)
    }

    /** The name a file is stored under: required files use their canonical lower-case name. */
    fun storedName(file: SourceFile): String = REQUIRED.firstOrNull { it.equals(file.name, ignoreCase = true) } ?: file.name
}

/** One imported file as measured on this device. [sha1] is empty for installs imported before the version check existed; VERIFY FILES fills it in. */
data class ManifestFile(val name: String, val size: Long, val md5: String, val sha1: String = "")

/** What a finished, verified import left on disk. Written last, so a missing manifest means the import did not complete. */
data class InstallManifest(val dir: String, val onSd: Boolean, val files: List<ManifestFile>, val importedAt: Long) {
    fun toJson(): String = JSONObject()
        .put("version", 1).put("dir", dir).put("onSd", onSd).put("importedAt", importedAt)
        .put("files", JSONArray().also { a -> files.forEach { a.put(JSONObject().put("name", it.name).put("size", it.size).put("md5", it.md5).put("sha1", it.sha1)) } })
        .toString(2)

    companion object {
        fun fromJson(text: String): InstallManifest? = try {
            val o = JSONObject(text)
            val arr = o.getJSONArray("files")
            InstallManifest(
                o.getString("dir"), o.optBoolean("onSd"),
                List(arr.length()) { i -> arr.getJSONObject(i).let { ManifestFile(it.getString("name"), it.getLong("size"), it.getString("md5"), it.optString("sha1", "")) } },
                o.optLong("importedAt"),
            )
        } catch (e: Exception) { null }
    }
}
