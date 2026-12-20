package io.github.twinportgames.voidstranger

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.drawerlayout.widget.DrawerLayout
import io.github.twinportgames.core.CompanionPresentation
import io.github.twinportgames.core.MenuModel
import io.github.twinportgames.core.NativeImage
import io.github.twinportgames.core.NativeView
import io.github.twinportgames.core.Shades
import io.github.twinportgames.core.TouchControlsPolicy
import io.github.twinportgames.voidstranger.data.InstallVerifier
import io.github.twinportgames.voidstranger.engine.GamepadRouter
import io.github.twinportgames.voidstranger.engine.GridProbe
import io.github.twinportgames.voidstranger.engine.Pad
import io.github.twinportgames.voidstranger.engine.RunnerHost
import java.io.File

/**
 * Runs Void Stranger through the Butterscotch runner. The controller reaches the game as a real gamepad (gamepad_*, ADR 0014)
 * so the game shows its own controller prompts. The companion screen is a Presentation on a second display (ADR 0003) or a
 * drawer in single-screen mode. Back (the Android button, not a controller button) opens an in-app menu; only "Quit to launcher" leaves.
 */
class GameActivity : Activity(), RunnerHost.Listener {
    private lateinit var paths: AppPaths
    private lateinit var settings: Settings
    private lateinit var policy: TouchControlsPolicy
    private lateinit var dm: DisplayManager
    private var runner: RunnerHost? = null
    private var router: GamepadRouter? = null
    private var companion: VsCompanion? = null
    private var presentation: CompanionPresentation? = null
    private var drawer: DrawerLayout? = null
    private var drawerHost: FrameLayout? = null
    private var surfaceHolder: FrameLayout? = null
    private var gameSurface: SurfaceView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var virtualPadConnected = false
    private var textFocus = false

    private val menuModel = MenuModel(4)
    private lateinit var menu: NativeView
    private var menuItems: List<Item> = emptyList()
    private var look: Look = Look.load(null, Shades.MONO)
    private var shades: Shades = Shades.MONO
    private var menuOpen = false
    private var menuPage = Page.MAIN
    private var lastBackAt = 0L
    private var navHatY = 0
    private val backCallback = OnBackInvokedCallback { handleBack() }

    private enum class Page { MAIN, SETTINGS }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = refreshCompanionTarget()
        override fun onDisplayRemoved(displayId: Int) = refreshCompanionTarget()
        override fun onDisplayChanged(displayId: Int) {}
    }

    private val poller = object : Runnable {
        override fun run() {
            runner?.let { companion?.onSnapshot(it.snapshot) }
            syncTextFocus()
            handler.postDelayed(this, 150)
        }
    }

    private val host = { wide: Boolean ->
        object : CompanionHost {
            override val wide = wide
            override fun pressPause() = this@GameActivity.pressPause()
            override fun notesDir(): File = paths.notesDir
            override fun fpsEnabled() = settings.fpsCounter
            override fun setFpsEnabled(enabled: Boolean) { settings.fpsCounter = enabled }
            override fun dataWinPath(): String? = paths.readManifest()?.let { File(it.dir, "data.win").path }
            override fun captureGame(onResult: (NativeImage?) -> Unit) = this@GameActivity.captureGame(onResult)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        paths = AppPaths(this)
        settings = Settings(SharedPrefsStore(this))
        policy = TouchControlsPolicy(settings.touchControls)
        val manifest = paths.readManifest()
        val problems = manifest?.let { InstallVerifier.quickCheck(it) } ?: listOf("no game data imported")
        if (manifest == null || problems.isNotEmpty()) {
            Toast.makeText(this, "Game data problem: ${problems.joinToString("; ")}. Import again from the launcher.", Toast.LENGTH_LONG).show()
            finish(); return
        }
        paths.activeSlotDir.mkdirs(); paths.logFile.parentFile?.mkdirs()
        val r = RunnerHost(
            File(manifest.dir, "data.win").path, paths.activeSlotDir.path, paths.logFile.path,
            // The HUD's own floor and locust numbers (see VsProbes).
            VsProbes.ALL, VsProbes.HUD_OBJECTS, this,
        )
        runner = r
        look = Look.load(File(manifest.dir, "data.win").path, shades)
        router = GamepadRouter(r)
        dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val surface = SurfaceView(this)
        gameSurface = surface
        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) { r.startRenderLoop(holder.surface) }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) { r.onSurfaceResized(width, height) }
            override fun surfaceDestroyed(holder: SurfaceHolder) { r.stopRenderLoop() }
        })
        val frame = FrameLayout(this)
        frame.setBackgroundColor(0xFF000000.toInt())
        frame.addView(surface, FrameLayout.LayoutParams(-1, -1))
        surfaceHolder = frame

        menu = NativeView(this, Screens.MAIN_W, Screens.MAIN_H) { bm -> Screens.menu(bm, look, menuItems, menuModel.selected, null) }.also { it.visibility = View.GONE; it.onTouch = ::menuTouch }
        frame.addView(menu, FrameLayout.LayoutParams(-1, -1))

        val dl = DrawerLayout(this)
        dl.addView(frame, DrawerLayout.LayoutParams(-1, -1))
        val panel = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        dl.addView(panel, DrawerLayout.LayoutParams((380 * resources.displayMetrics.density).toInt(), -1, Gravity.END))
        drawer = dl; drawerHost = panel
        setContentView(dl)

        window.setDecorFitsSystemWindows(false)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        (getSystemService(Context.INPUT_SERVICE) as InputManager).registerInputDeviceListener(router!!.listener, handler)
        dm.registerDisplayListener(displayListener, handler)
        refreshCompanionTarget()
        router!!.refresh()
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback)
    }

    // ---- RunnerHost.Listener (render thread) ----
    override fun onGameExited() { runOnUiThread { finish() } }
    override fun onStartFailed() { runOnUiThread { Toast.makeText(this, "The game could not start. See logs/latest.log in the app folder.", Toast.LENGTH_LONG).show(); finish() } }

    // ---- companion screen ----

    private fun refreshCompanionTarget() {
        val display: Display? = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
        val current = presentation?.display
        if (display != null && current?.displayId == display.displayId) return
        companion?.save()
        presentation?.dismiss(); presentation = null
        runner?.hudSplit = display != null
        drawerHost?.removeAllViews()
        if (display != null) {
            drawer?.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
            presentation = CompanionPresentation(this, display, { onTouched() }).also {
                val c = VsCompanion(it.context, host(true)); companion = c
                it.setContentView(c.view); it.show()
            }
        } else {
            drawer?.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
            val c = VsCompanion(this, host(false)); companion = c
            drawer?.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
                override fun onDrawerOpened(v: View) { c.setDrawerOpen(true) }
                override fun onDrawerClosed(v: View) { c.setDrawerOpen(false) }
            })
            drawerHost?.addView(c.view, ViewGroup.LayoutParams(-1, -1))
            addDrawerTab()
        }
        companion?.onStyleChanged = ::followPalette
        companion?.setDrawerOpen(false)
        companion?.setTouchButtonsVisible(policy.buttonsVisible)
    }

    /** A small tab on the game view opens the drawer in single-screen mode. */
    private fun addDrawerTab() {
        val frame = surfaceHolder ?: return
        frame.findViewWithTag<View>("tab")?.let { frame.removeView(it) }
        val k = Math.max(2, Math.round(3 * resources.displayMetrics.density))
        val tab = NativeView(this, 40, 14) { bm ->
            bm.clear(shades.bg); bm.brackets(0, 0, 40, 14, shades.dim, 4); look.font.draw(bm, 20 - look.font.width("NOTES") / 2, 1, "NOTES", shades.ink)
        }
        tab.tag = "tab"; tab.onTouch = { action, _, _ -> if (action == MotionEvent.ACTION_UP) drawer?.openDrawer(Gravity.END); true }
        frame.addView(tab, FrameLayout.LayoutParams(40 * k, 14 * k, Gravity.TOP or Gravity.END))
        frame.removeView(menu); frame.addView(menu, FrameLayout.LayoutParams(-1, -1)) // keep the menu above the tab
    }

    private fun followPalette(sh: Shades) {
        shades = sh
        look = Look.load(paths.readManifest()?.let { File(it.dir, "data.win").path }, sh)
        menu.redraw()
        surfaceHolder?.findViewWithTag<NativeView>("tab")?.redraw()
        drawerHost?.setBackgroundColor(sh.bg)
    }

    /** Copies the game surface and cuts the 224 x 128 playfield out of it at the game's own pixel size (a SHOT, one to one). */
    private fun captureGame(onResult: (NativeImage?) -> Unit) {
        val sv = gameSurface
        if (sv == null || sv.width <= 0 || sv.height <= 0) { onResult(null); return }
        val vp = runner?.snapshot?.viewport?.takeIf { it[2] > 0 && it[3] > 0 } ?: intArrayOf(0, 0, sv.width, sv.height)
        val bmp = android.graphics.Bitmap.createBitmap(sv.width, sv.height, android.graphics.Bitmap.Config.ARGB_8888)
        android.view.PixelCopy.request(sv, bmp, { result ->
            val out = if (result == android.view.PixelCopy.SUCCESS) {
                val px = IntArray(224 * 128)
                for (j in 0 until 128) for (i in 0 until 224) {
                    val sx = (vp[0] + (i * vp[2] + vp[2] / 2) / 224).coerceIn(0, bmp.width - 1)
                    val sy = (vp[1] + (j * vp[3] + vp[3] / 2) / 144).coerceIn(0, bmp.height - 1)
                    px[j * 224 + i] = bmp.getPixel(sx, sy) or (0xFF shl 24)
                }
                NativeImage(224, 128, px)
            } else null
            bmp.recycle()
            handler.post { onResult(out) }
        }, handler)
    }

    /** Typing a note needs the soft keyboard, so the companion window is focusable only while the notebook text field is open. */
    private fun syncTextFocus() {
        val editing = companion?.isTextEditing == true
        if (editing != textFocus) { textFocus = editing; router?.releaseAll(); presentation?.setTextFocus(editing); if (!editing) router?.refresh() }
    }

    /** Any focus change releases every held button so none stays stuck in the game (ADR 0015). */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        router?.releaseAll()
        if (hasFocus && !menuOpen) router?.refresh()
    }

    private fun onTouched() { policy.onTouch(); companion?.setTouchButtonsVisible(policy.buttonsVisible) }
    private fun noteGamepad() { policy.onGamepadInput(); companion?.setTouchButtonsVisible(policy.buttonsVisible) }

    /** The touch PAUSE button presses Start on the controller slot (or a virtual one when no controller is attached). */
    private fun pressPause() {
        if (menuOpen) return
        val r = runner ?: return
        var slot = router?.primarySlot ?: -1
        if (slot < 0) {
            slot = 0
            if (!virtualPadConnected) { r.gamepadConnected(0, "Touch controls"); virtualPadConnected = true }
        }
        r.gamepadButton(slot, Pad.START, true)
        handler.postDelayed({ r.gamepadButton(slot, Pad.START, false) }, 120)
    }

    // ---- input ----

    private fun isPhysicalPad(e: KeyEvent) = e.deviceId >= 0 && e.source and (InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK) != 0

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onTouched()
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
        if (isPhysicalPad(e)) noteGamepad()
        if (menuOpen) return menuKey(e)
        // ADR 0015: every controller button goes to the game, Select included. Only the Android Back button opens our menu.
        if (router?.handleKeyEvent(e) == true) return true
        return super.dispatchKeyEvent(e)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.source and InputDevice.SOURCE_JOYSTICK != 0 && ev.actionMasked == MotionEvent.ACTION_MOVE) {
            if (menuOpen) {
                val y = ev.getAxisValue(MotionEvent.AXIS_HAT_Y).let { if (it == 0f) ev.getAxisValue(MotionEvent.AXIS_Y) else it }
                val dir = if (y > 0.6f) 1 else if (y < -0.6f) -1 else 0
                if (dir != navHatY) { navHatY = dir; if (dir != 0) moveMenu(dir) }
                return true
            }
            if (Math.abs(ev.getAxisValue(MotionEvent.AXIS_HAT_X)) + Math.abs(ev.getAxisValue(MotionEvent.AXIS_HAT_Y)) > 0.5f) noteGamepad()
            if (router?.handleMotionEvent(ev) == true) return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    // ---- in-app menu ----

    private fun showPage(page: Page) {
        menuPage = page
        menuItems = when (page) {
            Page.MAIN -> listOf("RESUME", "SETTINGS", "SAVE EXPORT", "QUIT TO LAUNCHER").map { Item(it) }
            Page.SETTINGS -> listOf(
                "TOUCH CONTROLS: ${policy.mode.label.uppercase()}",
                "FPS COUNTER: ${if (settings.fpsCounter) "ON" else "OFF"}",
                "BACK",
            ).map { Item(it) }
        }
        menuModel.count = menuItems.size
        menuModel.reset(); menu.redraw()
    }

    private fun menuTouch(action: Int, x: Int, y: Int): Boolean {
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_DOWN) return true
        val h = Screens.menuHits(menuItems.size).firstOrNull { it.contains(x, y) } ?: return true
        val i = h.id.toInt()
        if (action == MotionEvent.ACTION_DOWN) { menuModel.select(i); menu.redraw() } else if (menuModel.selected == i) chooseMenu(i)
        return true
    }

    private fun openMenu() {
        if (menuOpen) return
        menuOpen = true
        router?.releaseAll() // nothing stays held in the game while the menu is up
        runner?.paused = true
        drawer?.closeDrawers()
        showPage(Page.MAIN)
        menu.visibility = View.VISIBLE
    }

    private fun closeMenu() {
        if (!menuOpen) return
        menuOpen = false
        menu.visibility = View.GONE
        router?.refresh()
        runner?.paused = false
    }

    private fun moveMenu(delta: Int) { menuModel.move(delta); menu.redraw() }

    private fun chooseMenu(index: Int) {
        when (menuPage) {
            Page.MAIN -> when (index) {
                0 -> closeMenu()
                1 -> showPage(Page.SETTINGS)
                2 -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, SaveTransfer.suggestedName()), REQ_EXPORT)
                3 -> finish()
            }
            Page.SETTINGS -> when (index) {
                0 -> { policy.mode = policy.mode.next(); settings.touchControls = policy.mode; companion?.setTouchButtonsVisible(policy.buttonsVisible); menu.redraw() }
                1 -> { settings.fpsCounter = !settings.fpsCounter; menu.redraw() }
                2 -> showPage(Page.MAIN)
            }
        }
    }

    /** A and Enter choose, B closes (or goes back a page), D-pad moves. */
    private fun menuKey(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return true
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> moveMenu(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> moveMenu(1)
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> if (e.repeatCount == 0) chooseMenu(menuModel.selected)
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT ->
                if (e.repeatCount == 0) { if (menuPage == Page.SETTINGS) showPage(Page.MAIN) else closeMenu() }
        }
        return true
    }

    /** Back opens the menu, and closes it again. */
    private fun handleBack() {
        val now = SystemClock.uptimeMillis()
        if (now - lastBackAt < 250) return // one press can arrive through both back paths
        lastBackAt = now
        if (menuOpen) { if (menuPage == Page.SETTINGS) showPage(Page.MAIN) else closeMenu() } else openMenu()
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onBackPressed() = handleBack()

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_EXPORT && resultCode == RESULT_OK && data?.data != null) {
            val msg = try { "Exported ${SaveTransfer.export(this, paths, data.data!!)} save files." } catch (e: Exception) { "Export failed: ${e.message}" }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    // ---- lifecycle ----

    override fun onPause() {
        super.onPause()
        runner?.paused = true
        router?.releaseAll()
        companion?.save()
    }

    override fun onResume() {
        super.onResume()
        router?.refresh()
        runner?.paused = menuOpen
        handler.removeCallbacks(poller); handler.post(poller)
    }

    override fun onStop() { super.onStop(); handler.removeCallbacks(poller) }

    override fun onDestroy() {
        handler.removeCallbacks(poller)
        if (::dm.isInitialized) dm.unregisterDisplayListener(displayListener)
        router?.let { (getSystemService(Context.INPUT_SERVICE) as InputManager).unregisterInputDeviceListener(it.listener) }
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
        companion?.close()
        presentation?.dismiss()
        runner?.shutdownAsync() // stops the runner off the UI thread; a later Play waits for it
        super.onDestroy()
    }

    private companion object { const val REQ_EXPORT = 1 }
}
