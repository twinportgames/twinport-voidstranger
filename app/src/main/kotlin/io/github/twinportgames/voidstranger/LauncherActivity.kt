package io.github.twinportgames.voidstranger

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import io.github.twinportgames.companionfocus.CompanionHost as CompanionCover
import io.github.twinportgames.core.NativeView
import io.github.twinportgames.core.Shades
import io.github.twinportgames.core.wrap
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
 * The app's own start screen (not an Android home launcher: only MAIN/LAUNCHER), drawn in the game's own style (ADR 0012).
 * First run asks for the user's own Void Stranger install and copies it, verified by size and MD5. After that the seven actions
 * are laid out like the game's pause menu, with the game's font and art read from the imported data.win. Before the import only
 * original pixels are used (the original [io.github.twinportgames.core.VoidFont]). The controller (D-pad, A, B) and touch both work
 * on the main screen; the companion screen shows the logo and the file status and is never focusable.
 */
class LauncherActivity : Activity() {
    private lateinit var paths: AppPaths
    private lateinit var settings: Settings
    private val ui = Handler(Looper.getMainLooper())
    private var shades = Shades.MONO
    private lateinit var mainView: NativeView
    private val toy by lazy { LocustToy(java.util.Random(), settings.locustBest) { settings.locustBest = it } }
    private var toyArt: LocustArt? = null
    private var lastTick = 0L
    private val tick = object : Runnable {
        override fun run() {
            val now = android.os.SystemClock.uptimeMillis()
            if (!toyVisible()) toy.abort() else if (toy.phase != LocustToy.Phase.IDLE) { toy.update((now - lastTick).toInt()); compView?.redraw() }
            lastTick = now
            if (compView != null) ui.postDelayed(this, 33)
        }
    }
    private var compView: NativeView? = null
    /** The launcher's own window on the second display and the focus guard (twinport-companion-focus): the bottom screen is ours while the launcher is in front. */
    private lateinit var cover: CompanionCover
    private var look: Look = Look.load(null, shades)
    private var status = ""
    private var busy = false
    private var confirmRemove = false
    private var page = Page.MAIN
    private var sel = 0
    private var scroll = 0
    private var licenseLines: List<String> = emptyList()
    private var licenseRows = 1
    private var dragY = -1
    private var navDir: Nav? = null

    private enum class Page { MAIN, IMPORT, SETTINGS, LICENSES }
    private class Entry(val item: Item, val act: () -> Unit)
    private enum class Mode { FIRST, DAMAGED, WARN, OK }
    private var mode = Mode.FIRST
    private var entries: List<Entry> = emptyList()
    private var problems: List<String> = emptyList()
    private var pinMismatch: List<String> = emptyList()
    private var filesText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        paths = AppPaths(this)
        settings = Settings(SharedPrefsStore(this))
        shades = Shades.unpack(settings.lastPalette) ?: Shades.MONO
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        mainView = NativeView(this, Screens.MAIN_W, Screens.MAIN_H) { bm -> drawMain(bm) }
        mainView.onTouch = ::mainTouch
        setContentView(mainView)
        window.setDecorFitsSystemWindows(false)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        cover = CompanionCover(
            this,
            content = { p -> companionWindowView(p.context) },
            onChanged = { showing -> if (!showing) { ui.removeCallbacks(tick); compView = null } },
        )
        refresh()
        // Only the first intent of this process: an activity recreated later must not replay the debug extras.
        if (!debugIntentHandled) { debugIntentHandled = true; handleDebugImport(intent) }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleDebugImport(intent) }

    // The companion window is up from start to stop (gone after Home), and the game's takes over from it without a gap when Play starts.
    override fun onStart() { super.onStart(); cover.onStart() }
    override fun onResume() { super.onResume(); cover.onResume(); shades = Shades.unpack(settings.lastPalette) ?: Shades.MONO; refresh() }
    override fun onPause() { super.onPause(); cover.onPause() }
    override fun onStop() { super.onStop(); ui.removeCallbacks(tick); toy.abort(); cover.onStop() }
    override fun onDestroy() { cover.onFinish(); super.onDestroy() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); cover.onWindowFocusChanged(hasFocus) }
    override fun onTopResumedActivityChanged(isTop: Boolean) { super.onTopResumedActivityChanged(isTop); cover.onTopResumedActivityChanged(isTop) }

    /** Called by the cover each time its window is built (start, display change, re-show): a fresh view every time. */
    private fun companionWindowView(context: Context): NativeView {
        val v = NativeView(context, Screens.COMP_W, Screens.COMP_H) { bm -> drawCompanion(bm) }
        v.onTouch = ::compTouch
        compView = v
        lastTick = android.os.SystemClock.uptimeMillis(); ui.removeCallbacks(tick); ui.postDelayed(tick, 33)
        return v
    }

    // ---- state ----

    private fun versionName() = packageManager.getPackageInfo(packageName, 0).versionName ?: ""

    private fun redraw() { mainView.redraw(); compView?.redraw() }

    private fun back() {
        when (page) { Page.MAIN -> {}; else -> { page = Page.MAIN; sel = 0; confirmRemove = false; buildEntries(); redraw() } }
    }

    private fun refresh() {
        val manifest = paths.readManifest()
        problems = manifest?.let { InstallVerifier.quickCheck(it) } ?: emptyList()
        val pin = if (manifest != null && problems.isEmpty()) PinnedBuild.check(manifest.files) else PinnedBuild.Result.Match
        pinMismatch = (pin as? PinnedBuild.Result.Mismatch)?.files ?: emptyList()
        mode = when {
            manifest == null -> Mode.FIRST
            problems.isNotEmpty() -> Mode.DAMAGED
            PinnedBuild.needsWarning(pin, manifest.importedAt, settings.versionWarningAcceptedFor) -> Mode.WARN
            else -> Mode.OK
        }
        filesText = if (manifest != null) "${manifest.files.size} files  ${manifest.files.sumOf { it.size } / (1024 * 1024)} MB on ${if (manifest.onSd) "SD card" else "internal storage"}" else ""
        look = Look.load(if (manifest != null && problems.isEmpty()) File(manifest.dir, "data.win").path else null, shades)
        toyArt = if (look.art != null) LocustArt.load() else null
        buildEntries()
        if (page == Page.LICENSES) loadLicenses()
        redraw()
    }

    private fun buildEntries() {
        val l = ArrayList<Entry>()
        fun add(label: String, enabled: Boolean = true, act: () -> Unit) { l += Entry(Item(label, enabled), { if (!busy && enabled) act() }) }
        val manifest = paths.readManifest()
        when (mode) {
            Mode.FIRST -> { add("IMPORT FOLDER") { pickFolder() }; add("IMPORT ZIP") { pickZip() }; add("IMPORT SAVES") { pickSaveImport() }; add("LICENSES") { openLicenses() } }
            Mode.DAMAGED -> { add("IMPORT FOLDER") { pickFolder() }; add("IMPORT ZIP") { pickZip() }; add("REMOVE GAME DATA") { removeData() }; add("LICENSES") { openLicenses() } }
            Mode.WARN -> {
                // Warn, never block: CONTINUE keeps the files and remembers the answer for this import; CANCEL discards the import.
                add("CONTINUE") { settings.versionWarningAcceptedFor = manifest!!.importedAt; refresh() }
                add("CANCEL") { removeData(); setStatus("IMPORT CANCELLED. THE FILES WERE REMOVED; SAVES WERE KEPT.") }
            }
            Mode.OK -> when (page) {
                Page.MAIN -> {
                    add("PLAY") { toy.abort(); startActivity(Intent(this, GameActivity::class.java)) }
                    add("IMPORT") { page = Page.IMPORT; sel = 0; buildEntries(); redraw() }
                    add("VERIFY FILES") { verify() }
                    add("EXPORT SAVES") { exportSaves() }
                    add("IMPORT SAVES") { pickSaveImport() }
                    add("SETTINGS") { page = Page.SETTINGS; sel = 0; confirmRemove = false; buildEntries(); redraw() }
                    add("LICENSES") { openLicenses() }
                }
                Page.IMPORT -> { add("IMPORT FOLDER") { pickFolder() }; add("IMPORT ZIP") { pickZip() }; add("BACK") { back() } }
                Page.SETTINGS -> {
                    add("FPS COUNTER: ${if (settings.fpsCounter) "ON" else "OFF"}") { settings.fpsCounter = !settings.fpsCounter; buildEntries(); redraw() }
                    add(if (confirmRemove) "TAP AGAIN: DELETE" else "REMOVE GAME DATA") { if (confirmRemove) removeData() else { confirmRemove = true; buildEntries(); redraw() } }
                    add("BACK") { back() }
                }
                Page.LICENSES -> {}
            }
        }
        if (mode == Mode.OK && page == Page.SETTINGS && sel >= l.size) sel = 0
        entries = l
        if (sel >= entries.size) sel = 0
    }

    private fun openLicenses() { page = Page.LICENSES; scroll = 0; loadLicenses(); redraw() }

    private fun loadLicenses() {
        val text = try { assets.open("licenses.txt").bufferedReader().use { it.readText() } } catch (e: Exception) { "LICENSE TEXT MISSING FROM THE APP." }
        licenseLines = look.font.wrap(text, 210)
    }

    // ---- drawing ----

    private fun shortStatus(): String? = status.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }?.let { if (it.length > 28) it.take(27) + "." else it }

    private fun drawMain(bm: io.github.twinportgames.core.NativeBitmap) {
        if (page == Page.LICENSES) {
            licenseRows = Screens.textPage(bm, look, "LICENSES", licenseLines, scroll, "B: BACK"); return
        }
        val items = entries.map { it.item }
        if (look.art == null) Screens.buttons(bm, look, "VOID STRANGER", "TWINPORT ${versionName()}" + if (mode == Mode.FIRST) " - FIRST RUN" else "", items, sel,
            if (mode == Mode.FIRST) "COPY YOUR OWN VOID STRANGER FOLDER TO THIS DEVICE, THEN PICK IT." else "THE GAME FILES NEED IMPORTING AGAIN.", shortStatus()?.uppercase())
        else Screens.menu(bm, look, items, sel, shortStatus())
    }

    /** The locust toy takes the companion while the launcher's main page is up and nothing needs saying; a status message shows first and a tap clears it. */
    private fun toyVisible() = mode == Mode.OK && page == Page.MAIN && toyArt != null && !busy && status.isBlank()

    private fun compTouch(action: Int, x: Int, y: Int): Boolean {
        when (action) {
            MotionEvent.ACTION_DOWN -> { if (!toyVisible()) { if (!busy && status.isNotBlank()) setStatus(""); return true }; toy.down(x, y); compView?.redraw() }
            MotionEvent.ACTION_MOVE -> if (toyVisible() && toy.move(x, y) > 0) compView?.redraw()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> toy.up()
        }
        return true
    }

    private fun drawCompanion(bm: io.github.twinportgames.core.NativeBitmap) {
        val art = toyArt
        if (art != null && toyVisible()) { LocustScreen.draw(bm, look, art, toy); return }
        when {
            mode == Mode.FIRST -> Screens.importCompanion(bm, look, status.ifBlank { null }?.uppercase())
            mode == Mode.DAMAGED -> Screens.importCompanion(bm, look, ("GAME DATA DAMAGED\n" + problems.joinToString("\n") + "\nIMPORT AGAIN FROM YOUR OWN INSTALL." + if (status.isNotBlank()) "\n$status" else "").uppercase())
            mode == Mode.WARN -> Screens.launcherCompanion(bm, look, "version check", filesText, PinnedBuild.WARNING + "\n" + pinMismatch.joinToString(", "), "different version")
            else -> Screens.launcherCompanion(bm, look, "version ${PinnedBuild.VERSION}", filesText, status.ifBlank { null },
                if (pinMismatch.isNotEmpty()) "not version ${PinnedBuild.VERSION}" else if (busy) "working..." else "files verified")
        }
    }

    // ---- input ----

    private fun move(dir: Nav) {
        if (busy) return
        if (page == Page.LICENSES) {
            val d = if (dir == Nav.DOWN) 1 else if (dir == Nav.UP) -1 else 0
            if (d != 0) { scroll = (scroll + d * 3).coerceIn(0, maxOf(0, licenseLines.size - licenseRows)); mainView.redraw() }
            return
        }
        val hits = if (look.art == null) Screens.buttonHits(entries.size) else Screens.menuHits(entries.size, look.font.lineHeight, look.art?.title)
        val next = LauncherNav.neighbour(hits, sel, dir)
        if (next != sel) { sel = next; mainView.redraw() }
    }

    private fun mainTouch(action: Int, x: Int, y: Int): Boolean {
        if (page == Page.LICENSES) {
            when (action) {
                MotionEvent.ACTION_DOWN -> dragY = y
                MotionEvent.ACTION_MOVE -> if (dragY >= 0 && Math.abs(y - dragY) >= 6) { move(if (y < dragY) Nav.DOWN else Nav.UP); dragY = y }
                MotionEvent.ACTION_UP -> { if (dragY >= 0 && y >= 124 && Math.abs(y - dragY) < 6) back(); dragY = -1 }
            }
            return true
        }
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_DOWN) return true
        val hits = if (look.art == null) Screens.buttonHits(entries.size) else Screens.menuHits(entries.size, look.font.lineHeight, look.art?.title)
        val h = hits.firstOrNull { it.contains(x, y) } ?: return true
        val i = h.id.toInt()
        if (action == MotionEvent.ACTION_DOWN) { sel = i; mainView.redraw() } else if (sel == i) entries[i].act()
        return true
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        cover.trackKey(e)
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0 || e.action == KeyEvent.ACTION_DOWN && (e.keyCode == KeyEvent.KEYCODE_DPAD_UP || e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> { move(Nav.UP); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { move(Nav.DOWN); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { move(Nav.LEFT); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { move(Nav.RIGHT); return true }
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> { if (page != Page.LICENSES && !busy) entries.getOrNull(sel)?.act?.invoke(); return true }
                KeyEvent.KEYCODE_BUTTON_B -> { if (page != Page.MAIN) back(); return true }
            }
        }
        if (e.keyCode == KeyEvent.KEYCODE_BUTTON_A || e.keyCode == KeyEvent.KEYCODE_BUTTON_B || e.keyCode == KeyEvent.KEYCODE_DPAD_UP || e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) return true
        return super.dispatchKeyEvent(e)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        cover.trackMotion(ev)
        if (ev.source and InputDevice.SOURCE_JOYSTICK != 0 && ev.actionMasked == MotionEvent.ACTION_MOVE) {
            val y = ev.getAxisValue(MotionEvent.AXIS_HAT_Y).let { if (it == 0f) ev.getAxisValue(MotionEvent.AXIS_Y) else it }
            val x = ev.getAxisValue(MotionEvent.AXIS_HAT_X).let { if (it == 0f) ev.getAxisValue(MotionEvent.AXIS_X) else it }
            val dir = if (y > 0.6f) Nav.DOWN else if (y < -0.6f) Nav.UP else if (x > 0.6f) Nav.RIGHT else if (x < -0.6f) Nav.LEFT else null
            if (dir != navDir) { navDir = dir; if (dir != null) move(dir) }
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() { if (page != Page.MAIN) back() else super.onBackPressed() }

    private fun setStatus(text: String) { status = text; redraw() }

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
        if (i?.getBooleanExtra("autoplay", false) == true) { i.removeExtra("autoplay"); startActivity(Intent(this, GameActivity::class.java).putExtra("single", i.getBooleanExtra("single", false))); return }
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
