package io.github.twinportgames.voidstranger

import java.util.Random

/**
 * The launcher's locust toy (ADR 0017): 30 second rounds of catching locusts on the companion screen. Pure logic on the
 * companion's 256 x 192 canvas; no Android, no art, no clock of its own. The caller feeds [update] elapsed time and the
 * pointer events. Its count and [best] are the toy's own: it never reads or writes the game's save or locust count.
 */
class LocustToy(private val rng: Random, best: Int, private val onNewBest: (Int) -> Unit) {
    enum class Phase { IDLE, ROUND, END }
    enum class Mode { REST, MOVE, FLASH, SHRINK }
    enum class Tap { NONE, STARTED, CAUGHT, MISSED }

    class Locust(var x: Float, var y: Float, var flip: Boolean) {
        var mode = Mode.REST
        var wait = 0       // ms left resting
        var age = 0        // ms in the current mode or move
        var frame = 0
        internal val moves = ArrayDeque<Move>()
        internal var move: Move? = null
        internal var x0 = 0f; internal var y0 = 0f
        val live get() = mode == Mode.REST || mode == Mode.MOVE
        val cx get() = x + SIZE / 2f
        val cy get() = y + SIZE / 2f
    }

    internal class Move(val x1: Float, val y1: Float, val ms: Int, val arc: Float)

    var phase = Phase.IDLE; private set
    var count = 0; private set
    var best = best; private set
    /** True in [Phase.END] when this round beat the previous best. */
    var newBest = false; private set
    var remainingMs = ROUND_MS; private set
    var endAgeMs = 0; private set
    val locusts = ArrayList<Locust>()
    private var spawnMs = 0
    private var lastX = Int.MIN_VALUE
    private var lastY = 0

    init { resetRow() }

    /** The seconds shown on the countdown (rounded up, so 0:00 shows only at the end). */
    val secondsLeft get() = (remainingMs + 999) / 1000

    // ---- rounds ----

    private fun resetRow() {
        locusts.clear()
        REST_XS.forEachIndexed { i, x -> locusts += Locust(x.toFloat(), REST_Y, i % 2 == 1).also { it.wait = nextWait() } }
    }

    private fun startRound() {
        resetRow()
        phase = Phase.ROUND; count = 0; newBest = false; remainingMs = ROUND_MS; spawnMs = 0; endAgeMs = 0
    }

    /** Ends a round in progress without a result (PLAY was pressed, or the launcher went away). The best is untouched. */
    fun abort() { if (phase != Phase.IDLE) { phase = Phase.IDLE; count = 0; newBest = false; remainingMs = ROUND_MS; resetRow() } }

    private fun endRound() {
        phase = Phase.END; endAgeMs = 0; remainingMs = 0
        newBest = count > best
        if (newBest) { best = count; onNewBest(count) }
        for (l in locusts) if (l.live) {      // settle on the floor where they are
            l.moves.clear(); l.mode = Mode.MOVE; l.age = 0; l.x0 = l.x; l.y0 = l.y
            l.move = Move(l.x, REST_Y, 300, 0f)
        }
    }

    // ---- time ----

    fun update(dtMs: Int) {
        val dt = dtMs.coerceIn(0, 100)
        if (phase == Phase.IDLE) return
        if (phase == Phase.END) endAgeMs += dt
        if (phase == Phase.ROUND) {
            remainingMs -= dt
            if (remainingMs <= 0) { remainingMs = 0; step(locusts, dt); endRound(); return }
            if (locusts.count { it.live } < MAX_LOCUSTS) {
                spawnMs += dt
                if (spawnMs >= SPAWN_MS) { spawnMs = 0; spawn() }
            } else spawnMs = 0
        }
        step(locusts, dt)
        locusts.removeAll { it.mode == Mode.SHRINK && it.age >= SHRINK_MS }
    }

    private fun spawn() {
        val fromLeft = rng.nextBoolean()
        val l = Locust(if (fromLeft) -SIZE.toFloat() else W.toFloat(), REST_Y, !fromLeft)
        l.mode = Mode.MOVE; l.x0 = l.x; l.y0 = l.y
        l.move = Move(40f + rng.nextInt(W - 96), REST_Y, 500, 12f)
        locusts += l
    }

    private fun nextWait() = WAIT_MIN + rng.nextInt(WAIT_MAX - WAIT_MIN + 1)

    private fun step(list: List<Locust>, dt: Int) {
        for (l in list) {
            l.age += dt
            when (l.mode) {
                Mode.REST -> { l.frame = 0; l.wait -= dt; if (l.wait <= 0 && phase == Phase.ROUND) plan(l) }
                Mode.MOVE -> advance(l, dt)
                Mode.FLASH -> { if (l.age >= FLASH_MS) { l.mode = Mode.SHRINK; l.age -= FLASH_MS } }
                Mode.SHRINK -> {}
            }
        }
    }

    private fun begin(l: Locust, m: Move) {
        l.mode = Mode.MOVE; l.move = m; l.age = 0; l.x0 = l.x; l.y0 = l.y
        if (m.x1 != l.x) l.flip = m.x1 < l.x
    }

    private fun advance(l: Locust, dt: Int) {
        val m = l.move ?: run { toRest(l); return }
        val t = (l.age.toFloat() / m.ms).coerceAtMost(1f)
        l.x = l.x0 + (m.x1 - l.x0) * t
        l.y = l.y0 + (m.y1 - l.y0) * t - m.arc * 4f * t * (1f - t)
        l.frame = 1 + (l.age / 120) % 2
        if (t >= 1f) {
            l.x = m.x1; l.y = m.y1
            val next = l.moves.removeFirstOrNull()
            if (next != null) begin(l, next) else toRest(l)
        }
    }

    private fun toRest(l: Locust) { l.mode = Mode.REST; l.move = null; l.frame = 0; l.age = 0; l.wait = nextWait() }

    /** A hop along the floor or a flit up and back down, away from the screen edges. */
    private fun plan(l: Locust) {
        val dir = if (rng.nextBoolean()) 1 else -1
        val maxX = (W - SIZE).toFloat()
        if (rng.nextInt(100) < 60) {
            val dx = dir * (30 + rng.nextInt(41))
            val x1 = (l.x + dx).coerceIn(0f, maxX)
            begin(l, Move(x1, REST_Y, 400, 10f))
        } else {
            val dx = dir * (10 + rng.nextInt(41))
            val x1 = (l.x + dx).coerceIn(0f, maxX)
            val top = (40 + rng.nextInt(70)).toFloat()
            l.moves.clear()
            l.moves += Move(x1, REST_Y, 1200, 0f)
            begin(l, Move((l.x + x1) / 2, top, 500, 0f))
        }
    }

    // ---- pointer ----

    /** A finger went down at canvas pixel ([x], [y]). */
    fun down(x: Int, y: Int): Tap {
        lastX = x; lastY = y
        when (phase) {
            Phase.IDLE -> { startRound(); return Tap.STARTED }
            Phase.END -> { if (endAgeMs >= RESTART_GUARD_MS) { startRound(); return Tap.STARTED }; return Tap.NONE }
            Phase.ROUND -> {}
        }
        val hit = locusts.filter { it.live }.minByOrNull { dist(it.cx, it.cy, x.toFloat(), y.toFloat()) }
        if (hit != null && dist(hit.cx, hit.cy, x.toFloat(), y.toFloat()) <= HIT_R) { catchIt(hit); return Tap.CAUGHT }
        if (hit != null && dist(hit.cx, hit.cy, x.toFloat(), y.toFloat()) <= NEAR_R) { hopAway(hit, x.toFloat()); return Tap.MISSED }
        return Tap.MISSED
    }

    /** A finger moved to ([x], [y]): a swipe catches every locust the stroke passes through. Returns how many. */
    fun move(x: Int, y: Int): Int {
        if (phase != Phase.ROUND || lastX == Int.MIN_VALUE) { lastX = x; lastY = y; return 0 }
        var n = 0
        for (l in locusts.filter { it.live }) {
            if (segDist(l.cx, l.cy, lastX.toFloat(), lastY.toFloat(), x.toFloat(), y.toFloat()) <= HIT_R) { catchIt(l); n++ }
        }
        lastX = x; lastY = y
        return n
    }

    fun up() { lastX = Int.MIN_VALUE }

    private fun catchIt(l: Locust) { l.mode = Mode.FLASH; l.age = 0; l.move = null; l.moves.clear(); count++ }

    private fun hopAway(l: Locust, fromX: Float) {
        val dir = if (l.cx < fromX) -1 else 1
        val x1 = (l.x + dir * (40 + rng.nextInt(30))).coerceIn(0f, (W - SIZE).toFloat())
        l.moves.clear(); begin(l, Move(x1, REST_Y, 350, 10f))
    }

    companion object {
        const val W = 256
        const val H = 192
        const val SIZE = 16
        const val FLOOR_Y = 160
        const val REST_Y = 146f
        const val ROUND_MS = 30_000
        const val MAX_LOCUSTS = 5
        const val SPAWN_MS = 2_000
        const val WAIT_MIN = 600
        const val WAIT_MAX = 1_600
        const val HIT_R = 12f
        const val NEAR_R = 48f
        const val FLASH_MS = 150
        const val SHRINK_MS = 250
        const val RESTART_GUARD_MS = 600
        val REST_XS = intArrayOf(24, 70, 118, 166, 212)

        fun dist(ax: Float, ay: Float, bx: Float, by: Float) = Math.hypot((ax - bx).toDouble(), (ay - by).toDouble()).toFloat()

        /** Distance from point (px, py) to the segment (ax, ay)-(bx, by). */
        fun segDist(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            if (len2 == 0f) return dist(px, py, ax, ay)
            val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
            return dist(px, py, ax + t * dx, ay + t * dy)
        }
    }
}
