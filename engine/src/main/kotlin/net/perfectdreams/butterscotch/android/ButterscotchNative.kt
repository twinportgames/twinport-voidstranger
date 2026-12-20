package net.perfectdreams.butterscotch.android

/**
 * JNI surface of libbutterscotch.so. The package and class name are fixed by the native side (main.c looks this class up by
 * name in JNI_OnLoad and exports Java_net_perfectdreams_butterscotch_android_ButterscotchNative_*), so this file keeps the
 * upstream name. It declares only the entry points Void Stranger needs. Everything render-side (startRunner, beginFrame,
 * the gamepad feed, stepAndDraw, the queries, stopRunner) must run on the one thread that owns the EGL context.
 * See io.github.twinportgames.voidstranger.engine.RunnerHost.
 */
object ButterscotchNative {
    const val CONTINUE = 0
    const val SHOULD_EXIT = 1
    const val CONTINUE_NO_SWAP = 2

    init {
        System.loadLibrary("butterscotch")
        init()
    }

    external fun init()
    external fun setActiveLogFile(path: String?)

    /** [osType] is GML os_type (0 = Windows, what the stock app reports by default). [hostFramebuffer] 0 draws straight to the window. */
    external fun startRunner(dataWinPath: String, savesPath: String, osType: Int, hostFramebuffer: Int): Boolean
    external fun beginFrame()
    external fun stepAndDraw(winW: Int, winH: Int, deltaTimeSeconds: Float): Int
    external fun getTargetFrameHz(): Int
    external fun stopRunner()
    external fun suspendAudio()
    external fun resumeAudio()

    // Gamepad feed (ADR 0014). Canonical slot indices: 0 = face1 .. 16 = home. Axes 0..3 = LH, LV, RH, RV.
    external fun gamepadConnected(device: Int, name: String?)
    external fun gamepadDisconnected(device: Int)
    external fun gamepadButton(device: Int, button: Int, isDown: Boolean)
    external fun gamepadAxis(device: Int, axis: Int, value: Float)

    // Twinport host queries (patch 0006). Render thread only.
    external fun getCurrentRoomIndex(): Int
    /** NaN when the object, instance, variable or cell does not exist or is not a number. */
    external fun peekObjectGridCell(objectName: String, varName: String, x: Int, y: Int): Double

    /** NaN when the global does not exist, is not an array, or the element is not a number. */
    external fun peekGlobalArrayReal(varName: String, index: Int): Double

    external fun countObjectInstances(objectName: String): Int

    // Game art from the user's own data.win (patch 0012). Independent of the runner; any thread, but one caller at a time (see GameArt).
    external fun artOpen(dataWinPath: String): Boolean
    external fun artClose()
    external fun artSpriteIndex(name: String): Int
    external fun artSpriteFrames(index: Int): Int
    /** 8 bytes (width, height as little-endian int32) then RGBA; null when unavailable. */
    external fun artSpriteFrameRgba(index: Int, frame: Int): ByteArray?
    /** [count, maxHeight, then per glyph: character, x, y, w, h, shift, offset]. */
    external fun artFontGlyphs(name: String): IntArray?
    external fun artFontImageRgba(name: String): ByteArray?

    // HUD split (patch 0012). Render thread only.
    /** Hides every object whose name starts with [prefix] and sits at y >= [minY] from the picture; [hudTake] then returns its pixels. */
    external fun hudSplit(on: Boolean, prefix: String, minY: Int)
    /** Asks for a HUD capture on the next frame and returns the previous one (8 byte header, RGBA, top row first), or null. */
    external fun hudTake(): ByteArray?
    /** The letterboxed game picture in surface pixels: x, y, w, h. */
    external fun getViewport(out: IntArray)

    @Volatile var currentTitle: String? = null
        private set
    @Volatile var gameWidth: Int = 0
        private set
    @Volatile var gameHeight: Int = 0
        private set

    @JvmStatic fun onTitleChanged(title: String) { currentTitle = title }
    @JvmStatic fun onGameSizeChanged(width: Int, height: Int) { gameWidth = width; gameHeight = height }
}
