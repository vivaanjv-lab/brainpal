package dev.brainpal.lite.core

/** Keeps the block screen up through brief non-Reel frames; says "hide" only after [ms] of continuous non-Reel screens. */
class HideDebounce(private val ms: Long = 1500) {
    private var since = 0L
    fun reelSeen() { since = 0L }
    fun notReel(now: Long): Boolean {
        if (since == 0L) since = now
        return if (now - since >= ms) { since = 0L; true } else false
    }
}
