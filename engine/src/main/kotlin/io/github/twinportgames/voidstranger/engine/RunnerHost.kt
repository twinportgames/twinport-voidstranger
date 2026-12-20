package io.github.twinportgames.voidstranger.engine

import android.util.Log
import android.view.Surface
import net.perfectdreams.butterscotch.android.ButterscotchNative
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** One numeric ds_grid cell the host wants to read from the running game each few frames. */
data class GridProbe(val objectName: String, val variableName: String, val x: Int, val y: Int)

/** What the render thread publishes for the UI. [probeValues] lines up with the probes (NaN when unavailable). */
data class RunnerSnapshot(
    val fps: Int = 0,
    val roomIndex: Int = -1,
    val probeValues: DoubleArray = DoubleArray(0),
    /** global.palette_array: 4 colours x (r, g, b) in 0..1 (the current palette of the game), or NaNs before it is set. */
    val palette: DoubleArray = DoubleArray(12) { Double.NaN },
    /** Live instance counts of [RunnerHost]'s presence objects, in order. */
    val presence: IntArray = IntArray(0),
    /** The HUD row picture (8 byte header, RGBA) while the HUD is split off the main screen; null otherwise or before the first capture. */
    val hud: ByteArray? = null,
    /** The letterboxed game picture in surface pixels: x, y, w, h. */
    val viewport: IntArray = IntArray(4),
)

/**
 * Owns the EGL context and the single render thread, runs the Butterscotch loop and applies the queued gamepad events.
 * Everything that touches libbutterscotch happens on that thread (the native runner is not thread-safe).
 *
 * Lifecycle: [startRenderLoop] on surfaceCreated, [stopRenderLoop] on surfaceDestroyed (runner and GL context survive),
 * [shutdown] when the activity is destroyed (tears the runner down so a later start works).
 */
class RunnerHost(
    private val dataWinPath: String,
    private val savesPath: String,
    private val logPath: String,
    private val probes: List<GridProbe> = emptyList(),
    private val presenceObjects: List<String> = emptyList(),
    private val listener: Listener,
) : GamepadSink {
    interface Listener {
        /** The game asked to exit (game_end). Called on the render thread. */
        fun onGameExited()
        /** The runner could not start. Called on the render thread. */
        fun onStartFailed()
    }

    private val exec: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "ButterscotchGL") }
    private val egl = EglHost()
    private val queue = ConcurrentLinkedQueue<Runnable>()
    @Volatile private var looping = false
    @Volatile var paused = false
    /** True while a companion screen on another display shows the game's HUD row (it is then hidden from the main picture). */
    @Volatile var hudSplit = false
    private var hudApplied = false
    @Volatile private var hudPixels: ByteArray? = null
    private val viewport = IntArray(4)
    @Volatile var snapshot = RunnerSnapshot()
        private set
    private var loop: Future<*>? = null
    private var runnerStarted = false
    private var holdsGate = false
    @Volatile private var closed = false

    // ---- thread-safe input; applied between beginFrame and stepAndDraw ----
    override fun gamepadConnected(slot: Int, name: String?) { queue.add(Runnable { ButterscotchNative.gamepadConnected(slot, name) }) }
    override fun gamepadDisconnected(slot: Int) { queue.add(Runnable { ButterscotchNative.gamepadDisconnected(slot) }) }
    override fun gamepadButton(slot: Int, button: Int, isDown: Boolean) { queue.add(Runnable { ButterscotchNative.gamepadButton(slot, button, isDown) }) }
    override fun gamepadAxis(slot: Int, axis: Int, value: Float) { queue.add(Runnable { ButterscotchNative.gamepadAxis(slot, axis, value) }) }

    fun onSurfaceResized(width: Int, height: Int) { if (!closed) exec.submit { egl.updateSize(width, height) } }

    fun startRenderLoop(surface: Surface) {
        if (closed) return
        check(loop == null) { "render loop already running" }
        looping = true
        loop = exec.submit { runLoop(surface) }
    }

    /** Blocks until the loop has left the surface (the surface must not be used after surfaceDestroyed returns). */
    fun stopRenderLoop() {
        looping = false
        loop?.get()
        loop = null
    }

    /**
     * Stops the loop and tears the runner and the GL context down. Safe to call from any thread and more than once; a game
     * save is synchronous inside a frame, so stopping between frames never leaves a save half written. A later [RunnerHost]
     * waits for this to finish before it starts its own runner (the native runner is a singleton).
     */
    fun shutdown() {
        if (closed) return
        closed = true
        Log.w(TAG, "shutdown begin")
        stopRenderLoop()
        exec.submit {
            if (runnerStarted) {
                ButterscotchNative.stopRunner()
                runnerStarted = false
            }
            egl.teardown()
            if (holdsGate) { ButterscotchNative.setActiveLogFile(null); releaseGate() }
        }.get()
        exec.shutdown()
        Log.w(TAG, "shutdown done")
    }

    private fun runLoop(surface: Surface) {
        try {
            if (!egl.bindWindow(surface)) { Log.e(TAG, "EGL bind failed"); return }
            if (!runnerStarted) {
                // The native runner and its log file are process-wide singletons: wait for a previous host (an activity that
                // is still finishing) to tear its runner down before starting ours.
                if (!gate.tryAcquire(15, java.util.concurrent.TimeUnit.SECONDS)) { Log.e(TAG, "previous runner never shut down"); listener.onStartFailed(); return }
                holdsGate = true
                ButterscotchNative.setActiveLogFile(logPath)
                // osType 0 = Windows: the value the stock app reports, and what V3/V4 ran with.
                if (!ButterscotchNative.startRunner(dataWinPath, savesPath, 0, 0)) {
                    Log.e(TAG, "startRunner failed for $dataWinPath")
                    ButterscotchNative.setActiveLogFile(null)
                    releaseGate()
                    listener.onStartFailed()
                    return
                }
                runnerStarted = true
            }
            var last = System.nanoTime()
            var audioOn = false
            var frames = 0
            var fpsFrames = 0
            var fpsSince = last
            var fps = 0
            while (looping && egl.hasSurface) {
                if (paused) {
                    ButterscotchNative.suspendAudio(); audioOn = false
                    drainInput() // keep connect/disconnect order while the game is parked
                    while (paused && looping) Thread.sleep(30)
                    last = System.nanoTime() // no giant delta_time spike after resuming
                    if (!looping) break
                }
                if (!audioOn) { ButterscotchNative.resumeAudio(); audioOn = true }
                val start = System.nanoTime()
                val dt = ((start - last) / 1_000_000_000.0).toFloat()
                last = start
                if (hudSplit != hudApplied) {
                    hudApplied = hudSplit
                    ButterscotchNative.hudSplit(hudApplied, HUD_PREFIX, HUD_MIN_Y)
                    if (!hudApplied) hudPixels = null
                }
                ButterscotchNative.beginFrame()
                drainInput()
                val status = ButterscotchNative.stepAndDraw(egl.width, egl.height, dt)
                when (status) {
                    ButterscotchNative.CONTINUE, ButterscotchNative.CONTINUE_NO_SWAP -> {
                        if (status == ButterscotchNative.CONTINUE) { egl.swapBuffers(); fpsFrames++ }
                        frames++
                        if (hudApplied && frames % 4 == 0) ButterscotchNative.hudTake()?.let { hudPixels = it }
                        if (frames % 10 == 0) {
                            ButterscotchNative.getViewport(viewport)
                            val now = System.nanoTime()
                            if (now - fpsSince >= 500_000_000L) {
                                fps = (fpsFrames * 1_000_000_000L / (now - fpsSince)).toInt()
                                fpsFrames = 0; fpsSince = now
                            }
                            snapshot = RunnerSnapshot(
                                fps, ButterscotchNative.getCurrentRoomIndex(),
                                DoubleArray(probes.size) { i -> probes[i].let { ButterscotchNative.peekObjectGridCell(it.objectName, it.variableName, it.x, it.y) } },
                                DoubleArray(12) { ButterscotchNative.peekGlobalArrayReal("palette_array", it) },
                                IntArray(presenceObjects.size) { ButterscotchNative.countObjectInstances(presenceObjects[it]) },
                                hudPixels, viewport.copyOf(),
                            )
                        }
                        val hz = ButterscotchNative.getTargetFrameHz().toLong()
                        if (hz > 0) pace(start + 1_000_000_000L / hz)
                    }
                    else -> { listener.onGameExited(); break }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "render loop crashed", t)
        } finally {
            egl.unbindWindow()
            if (runnerStarted) ButterscotchNative.suspendAudio()
        }
    }

    private fun drainInput() {
        while (true) (queue.poll() ?: break).run()
    }

    private fun pace(deadline: Long) {
        val remaining = deadline - System.nanoTime()
        if (remaining > 2_000_000L) Thread.sleep((remaining - 1_000_000L) / 1_000_000L)
        while (System.nanoTime() < deadline) { /* spin the last millisecond */ }
    }

    companion object {
        private const val TAG = "RunnerHost"
        /** The HUD row's objects are the obj_floor_* family, placed in the bottom 16 pixel row (y >= 128) of the 224 x 144 picture. */
        const val HUD_PREFIX = "obj_floor_"
        const val HUD_MIN_Y = 128
        /** One runner at a time per process. */
        private val gate = java.util.concurrent.Semaphore(1)
    }

    /** [shutdown] on a background thread, so closing the activity never blocks the UI thread. */
    fun shutdownAsync() { Thread({ shutdown() }, "RunnerShutdown").start() }

    private fun releaseGate() { if (holdsGate) { holdsGate = false; gate.release() } }
}
