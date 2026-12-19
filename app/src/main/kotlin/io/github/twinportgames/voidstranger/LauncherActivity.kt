package io.github.twinportgames.voidstranger

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.twinportgames.core.PixelButton
import io.github.twinportgames.core.PixelLabel
import io.github.twinportgames.core.PixelStyle
import io.github.twinportgames.voidstranger.data.DirSource
import io.github.twinportgames.voidstranger.data.GameFiles
import io.github.twinportgames.voidstranger.data.ImportException
import io.github.twinportgames.voidstranger.data.ImportSource
import io.github.twinportgames.voidstranger.data.Importer
import io.github.twinportgames.voidstranger.data.InstallVerifier
import io.github.twinportgames.voidstranger.data.PinnedBuild
import java.io.File
import kotlin.concurrent.thread

/**
 * The app's own start screen (not an Android home launcher: only MAIN/LAUNCHER). First run asks for the user's own Void
 * Stranger install and copies it, verified by size and MD5. After that: Play, save export/import, settings.
 */
class LauncherActivity : Activity() {
    private lateinit var paths: AppPaths
    private lateinit var settings: Settings
    private val ui = Handler(Looper.getMainLooper())
    private val style by lazy { PixelStyle.monochrome(resources.displayMetrics.density) }
    private lateinit var column: LinearLayout
    private var status = ""
    private var busy = false
    private var confirmRemove = false
    private var showingLicenses = false
    private lateinit var statusLabel: PixelLabel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        paths = AppPaths(this)
        settings = Settings(SharedPrefsStore(this))
        val density = resources.displayMetrics.density
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (24 * density).toInt(); setPadding(p, p, p, p)
        }
        val holder = LinearLayout(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(column, LinearLayout.LayoutParams((560 * density).toInt(), -2))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(style.bg); isFillViewport = true; addView(holder, -1, -2) })
        statusLabel = PixelLabel(this, { status }, 1).also { it.applyStyle(style) }
        refresh()
        // Only the first intent of this process: an activity recreated later must not replay the debug extras.
        if (!debugIntentHandled) { debugIntentHandled = true; handleDebugImport(intent) }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleDebugImport(intent) }

    override fun onResume() { super.onResume(); refresh() }

    // ---- screen ----

    private fun label(text: String, scale: Int, centered: Boolean = false, bottom: Int = 12) =
        PixelLabel(this, { text }, scale, centered).also { it.applyStyle(style); column.addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (bottom * resources.displayMetrics.density).toInt() }) }

    private fun button(text: () -> String, filled: Boolean = false, enabled: Boolean = true, tap: () -> Unit): PixelButton {
        val b = PixelButton(this, text) { if (!busy) tap() }
        b.filled = filled; b.textScale = 2; b.applyStyle(style); b.isEnabled = enabled; b.alpha = if (enabled) 1f else 0.4f
        column.addView(b, LinearLayout.LayoutParams(-1, (60 * resources.displayMetrics.density).toInt()).apply { topMargin = (10 * resources.displayMetrics.density).toInt() })
        return b
    }

    private fun showLicenses() { showingLicenses = true; refresh() }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() { if (showingLicenses) { showingLicenses = false; refresh() } else super.onBackPressed() }

    private fun refresh() {
        column.removeAllViews()
        if (showingLicenses) {
            label("LICENSES", 4, true, 12)
            val text = try { assets.open("licenses.txt").bufferedReader().use { it.readText() } } catch (e: Exception) { "LICENSE TEXT MISSING FROM THE APP." }
            val back = button({ "BACK" }, true) { showingLicenses = false; refresh() }
            column.addView(LicensesView(this, text).also { it.applyStyle(style) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (14 * resources.displayMetrics.density).toInt() })
            back.requestFocus()
            return
        }
        label("VOID STRANGER", 4, true, 4)
        label("TWINPORT  V" + (packageManager.getPackageInfo(packageName, 0).versionName ?: ""), 1, true, 20)
        val manifest = paths.readManifest()
        val problems = manifest?.let { InstallVerifier.quickCheck(it) } ?: emptyList()
        var first: View? = null
        val pin = if (manifest != null && problems.isEmpty()) PinnedBuild.check(manifest.files) else PinnedBuild.Result.Match
        if (manifest != null && PinnedBuild.needsWarning(pin, manifest.importedAt, settings.versionWarningAcceptedFor)) {
            // Warn, never block: CONTINUE keeps the files and remembers the answer for this import; CANCEL discards the import.
            label("DIFFERENT VERSION", 3, true, 12)
            label(PinnedBuild.WARNING, 2, bottom = 12)
            label("DIFFERENT FILES: " + (pin as PinnedBuild.Result.Mismatch).files.joinToString(", ").uppercase(), 1, bottom = 8)
            button({ "CONTINUE" }, true) { settings.versionWarningAcceptedFor = manifest.importedAt; refresh() }.also { first = it }
            button({ "CANCEL" }) { removeData(); setStatus("IMPORT CANCELLED. THE FILES WERE REMOVED; SAVES WERE KEPT.") }
            val gap = (14 * resources.displayMetrics.density).toInt()
            (statusLabel.parent as? android.view.ViewGroup)?.removeView(statusLabel)
            column.addView(statusLabel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap })
            statusLabel.update()
            first?.requestFocus()
            return
        }
        when {
            manifest == null -> {
                label("FIRST RUN\nChoose your Void Stranger game folder, or a .zip of it, from your PC copy. Every file is checked after copying.", 1, bottom = 8)
                first = button({ "IMPORT FOLDER" }, true) { pickFolder() }
                button({ "IMPORT ZIP" }) { pickZip() }
                button({ "IMPORT SAVES" }) { pickSaveImport() }
            }
            problems.isNotEmpty() -> {
                label("GAME DATA DAMAGED\n" + problems.joinToString("\n").uppercase() + "\nIMPORT AGAIN FROM YOUR OWN INSTALL.", 1, bottom = 8)
                first = button({ "IMPORT FOLDER" }, true) { pickFolder() }
                button({ "IMPORT ZIP" }) { pickZip() }
                button({ "REMOVE GAME DATA" }) { removeData() }
            }
            else -> {
                val mb = manifest.files.sumOf { it.size } / (1024 * 1024)
                label("${manifest.files.size} FILES, $mb MB ON ${if (manifest.onSd) "SD CARD" else "INTERNAL STORAGE"}", 1, bottom = 4)
                if (pin is PinnedBuild.Result.Mismatch) label("NOT VOID STRANGER ${PinnedBuild.VERSION} (YOU CHOSE TO CONTINUE)", 1, bottom = 4)
                first = button({ "PLAY" }, true) { startActivity(Intent(this, GameActivity::class.java)) }
                button({ "VERIFY FILES" }) { verify() }
                button({ "EXPORT SAVES" }) { exportSaves() }
                button({ "IMPORT SAVES" }) { pickSaveImport() }
                button({ "TOUCH CONTROLS: ${settings.touchControls.label.uppercase()}" }) { settings.touchControls = settings.touchControls.next(); refresh() }
                button({ "FPS COUNTER: ${if (settings.fpsCounter) "ON" else "OFF"}" }) { settings.fpsCounter = !settings.fpsCounter; refresh() }
                button({ "IMPORT AGAIN" }) { pickFolder() }
                button({ if (confirmRemove) "TAP AGAIN: DELETE GAME DATA" else "REMOVE GAME DATA" }) { if (confirmRemove) removeData() else { confirmRemove = true; refresh() } }
            }
        }
        button({ "LICENSES" }) { showLicenses() }
        val gap = (14 * resources.displayMetrics.density).toInt()
        (statusLabel.parent as? android.view.ViewGroup)?.removeView(statusLabel)
        column.addView(statusLabel, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap })
        statusLabel.update()
        first?.requestFocus()
    }

    private fun setStatus(text: String) { status = text; statusLabel.update() }

    // ---- import ----

    private fun pickFolder() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_FOLDER)

    private fun pickZip() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")), REQ_ZIP)

    private fun pickSaveImport() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_SAVES_IN)

    private fun exportSaves() = startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, SaveTransfer.suggestedName()), REQ_SAVES_OUT)

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_FOLDER -> runImport { SafTreeSource(this, uri) }
            REQ_ZIP -> runImport { SafZipSource(this, uri) }
            REQ_SAVES_OUT -> background("EXPORTING SAVES") { "EXPORTED ${SaveTransfer.export(this, paths, uri)} SAVE FILES" }
            REQ_SAVES_IN -> background("IMPORTING SAVES") { "IMPORTED ${SaveTransfer.import(this, paths, uri)} SAVE FILES. THE OLD SAVES WERE KEPT AS SAVES.PREVIOUS." }
        }
    }

    /** Debug builds only: `--es import_dir <folder>` imports a staged install without the picker, `--ez autoplay true` presses Play (used for device tests). */
    private fun handleDebugImport(i: Intent?) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        if (i?.getBooleanExtra("autoplay", false) == true) { i.removeExtra("autoplay"); startActivity(Intent(this, GameActivity::class.java)); return }
        val dir = i?.getStringExtra("import_dir") ?: return
        i.removeExtra("import_dir")
        runImport { DirSource(File(dir)) }
    }

    private fun runImport(open: () -> ImportSource) {
        if (busy) return
        busy = true; confirmRemove = false
        setStatus("READING THE SOURCE...")
        thread(name = "import") {
            val msg = try {
                val source = open()
                try {
                    val plan = GameFiles.plan(source.list())
                    if (!plan.ok) throw io.github.twinportgames.voidstranger.data.MissingFilesException(plan.missing)
                    val target = paths.chooseStorage(plan.totalBytes)
                    val old = paths.readManifest()
                    paths.deleteManifest() // not playable until the new copy is proven good
                    var lastUi = 0L
                    val manifest = Importer(target.dir).import(source, plan, target.onSd, { p ->
                        val now = System.currentTimeMillis()
                        if (now - lastUi > 250) { lastUi = now; ui.post { setStatus("COPYING ${p.name.uppercase()}  (${p.fileIndex + 1}/${p.fileCount})\n${p.bytesDone / (1024 * 1024)} OF ${p.bytesTotal / (1024 * 1024)} MB") } }
                    })
                    paths.writeManifest(manifest)
                    if (old != null && old.dir != manifest.dir) File(old.dir).deleteRecursively()
                    "IMPORT DONE: ${manifest.files.size} FILES COPIED AND VERIFIED (SIZE + MD5) ON ${if (target.onSd) "THE SD CARD" else "INTERNAL STORAGE"}."
                } finally { (source as? AutoCloseable)?.close() }
            } catch (e: ImportException) {
                "IMPORT FAILED\n${e.message}".uppercase()
            } catch (e: Exception) {
                "IMPORT FAILED\n${e.javaClass.simpleName}: ${e.message}".uppercase()
            }
            ui.post { busy = false; refresh(); setStatus(msg) }
        }
    }

    private fun verify() {
        val m = paths.readManifest() ?: return
        busy = true
        thread(name = "verify") {
            val check = InstallVerifier.fullCheckHashes(m) { name -> ui.post { setStatus("CHECKING ${name.uppercase()}...") } }
            // Installs from before the version check have no SHA-1 yet: record what was measured so the check can run.
            if (check.problems.isEmpty() && check.measured != m) paths.writeManifest(check.measured)
            val pin = if (check.problems.isEmpty()) PinnedBuild.check(check.measured.files) else PinnedBuild.Result.Match
            val ask = PinnedBuild.needsWarning(pin, m.importedAt, settings.versionWarningAcceptedFor)
            ui.post {
                busy = false
                if (ask) { refresh() } // shows the version warning with CONTINUE and CANCEL
                else setStatus(
                    if (check.problems.isNotEmpty()) "PROBLEMS\n" + check.problems.joinToString("\n").uppercase()
                    else "ALL ${m.files.size} FILES MATCH THEIR SIZE AND MD5." + if (pin is PinnedBuild.Result.Mismatch) "\nNOT VOID STRANGER ${PinnedBuild.VERSION}, AS YOU CHOSE." else ""
                )
            }
        }
    }

    private fun background(title: String, work: () -> String) {
        busy = true; setStatus("$title...")
        thread(name = "task") {
            val msg = try { work() } catch (e: Exception) { "FAILED: ${e.message}".uppercase() }
            ui.post { busy = false; setStatus(msg) }
        }
    }

    private fun removeData() {
        paths.readManifest()?.let { File(it.dir).deleteRecursively() }
        paths.deleteManifest(); confirmRemove = false
        refresh(); setStatus("GAME DATA REMOVED. SAVES WERE KEPT.")
    }

    private companion object {
        var debugIntentHandled = false
        const val REQ_FOLDER = 1
        const val REQ_ZIP = 2
        const val REQ_SAVES_OUT = 3
        const val REQ_SAVES_IN = 4
    }
}
