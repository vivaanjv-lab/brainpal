package dev.brainpal.lite.core

/** While a block applies and a Reel is still on screen, escalate: Back, then Home, then a full-screen BrainPal activity. Rate-limited. */
class Escalation(private val gapMs: Long = 2000) {
    enum class Step { NONE, BACK, HOME, ACTIVITY }
    private var n = 0
    private var last = Long.MIN_VALUE / 2
    fun reset() { n = 0; last = Long.MIN_VALUE / 2 }
    fun next(now: Long): Step {
        if (now - last < gapMs) return Step.NONE
        last = now
        val s = when (n) { 0 -> Step.BACK; 1 -> Step.HOME; else -> Step.ACTIVITY }
        n++
        return s
    }
}
