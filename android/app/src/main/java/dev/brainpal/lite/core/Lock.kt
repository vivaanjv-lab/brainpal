package dev.brainpal.lite.core

/** Study-hours window. [days]: 1=Monday..7=Sunday. Windows may cross midnight (end < start). */
data class Schedule(val enabled: Boolean = false, val days: Set<Int> = emptySet(), val startMin: Int = 9 * 60, val endMin: Int = 18 * 60)

/**
 * Commitment lock. [lockedUntil]: fixed end of the lock. [unlockAt]: end of a requested cooldown (0 = none).
 * The lock ends at lockedUntil, or when a requested cooldown has run out, whichever is first.
 * There is no secret: a lost code can never keep him locked out of anything but his own settings.
 */
data class LockState(val lockedUntil: Long = 0, val unlockAt: Long = 0, val lockedSince: Long = 0)

object Lock {
    const val COOLDOWN_MS = 24 * 3_600_000L

    fun active(l: LockState, now: Long) = now < l.lockedUntil && !(l.unlockAt > 0 && now >= l.unlockAt)
    fun endsAt(l: LockState) = if (l.unlockAt in 1 until l.lockedUntil) l.unlockAt else l.lockedUntil

    fun lock(now: Long, durationMs: Long) = LockState(lockedUntil = now + durationMs, lockedSince = now)
    /** Starts the 24h cooldown once; asking again does not restart it. */
    fun requestUnlock(l: LockState, now: Long) = if (active(l, now) && l.unlockAt == 0L) l.copy(unlockAt = now + COOLDOWN_MS) else l
    fun cancelUnlock(l: LockState) = l.copy(unlockAt = 0)

    fun inWindow(s: Schedule, dayOfWeek: Int, minuteOfDay: Int): Boolean {
        if (!s.enabled || s.days.isEmpty()) return false
        if (s.startMin == s.endMin) return false
        return if (s.startMin < s.endMin) dayOfWeek in s.days && minuteOfDay in s.startMin until s.endMin
        else (dayOfWeek in s.days && minuteOfDay >= s.startMin) || ((if (dayOfWeek == 1) 7 else dayOfWeek - 1) in s.days && minuteOfDay < s.endMin)
    }

    /** The schedule can only be switched off or shortened when not locked. Returns the schedule that applies. */
    fun effectiveSchedule(requested: Schedule, current: Schedule, locked: Boolean) = if (locked) current else requested
}

/**
 * Trusted clock. Within one boot, wall-clock jumps (user changes the time) are ignored: time advances with the monotonic clock.
 * Across a reboot the wall clock is used, but never earlier than the latest time already seen.
 */
class ClockGuard(private var anchorWall: Long = 0, private var anchorElapsed: Long = 0, private var lastSeen: Long = 0, private var bootId: Long = 0) {
    val state: List<Long> get() = listOf(anchorWall, anchorElapsed, lastSeen, bootId)

    fun now(wall: Long, elapsed: Long, boot: Long): Long {
        if (anchorWall == 0L || boot != bootId || elapsed < anchorElapsed) {
            // first run, or new boot: re-anchor, never going back in time
            anchorWall = maxOf(wall, lastSeen); anchorElapsed = elapsed; bootId = boot
        }
        val t = anchorWall + (elapsed - anchorElapsed)
        lastSeen = maxOf(lastSeen, t)
        return t
    }
}
