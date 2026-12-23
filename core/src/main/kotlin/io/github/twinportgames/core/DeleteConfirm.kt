package io.github.twinportgames.core

/**
 * The "DELETE THIS PAGE?" box of the companion notebook: where its parts are, and how a tap answers it. Touch only (ADR 0015).
 * Canvas pixels. NO is the default, on the right above the DELETE PAGE tap; YES is on the left. A tap outside the box is NO.
 * For [DEAD_MS] after it opens every tap is ignored, so a fast second tap on DELETE PAGE cannot land on YES.
 */
class DeleteConfirm(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    enum class Answer { IGNORED, YES, NO }

    private var openedAt = 0L
    var isOpen = false
        private set

    fun open() { isOpen = true; openedAt = clock() }
    fun close() { isOpen = false }

    /** Answers a tap at canvas ([x], [y]) for a page drawn at [pageY]. Closes the box when it returns YES or NO. */
    fun tap(x: Int, y: Int, pageY: Int): Answer {
        if (!isOpen || clock() - openedAt < DEAD_MS) return Answer.IGNORED
        val a = when {
            yes(pageY).contains(x, y) -> Answer.YES
            box(pageY).contains(x, y) && !no(pageY).contains(x, y) -> return Answer.IGNORED
            else -> Answer.NO
        }
        isOpen = false
        return a
    }

    companion object {
        const val DEAD_MS = 300L
        fun box(pageY: Int) = Hit(40, pageY + 34, 176, 60, "confirm")
        fun yes(pageY: Int) = Hit(54, pageY + 67, 56, 18, "yes")
        fun no(pageY: Int) = Hit(138, pageY + 67, 64, 18, "no")
    }
}
