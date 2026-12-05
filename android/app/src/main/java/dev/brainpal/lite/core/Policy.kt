package dev.brainpal.lite.core

/** User-configurable limits. 0 disables a feature. */
data class Settings(
    val limit: Int = 0,            // daily reels; 0 = no limit
    val warnBefore: Int = 5,       // warn when this many reels remain
    val checkInEvery: Int = 0,     // check-in every N reels; 0 = off
    val hardBlock: Boolean = false,// block the Reels feed at the limit until local midnight
    val snoozeMin: Int = 15,
    val breakMin: Int = 10,
    val countdownSec: Int = 10,    // wait before "Continue" is enabled
)

data class PolicyState(
    val day: String = "",
    val snoozeUntil: Long = 0,     // suppresses check-ins and soft limit prompts (never the hard block or a break)
    val breakUntil: Long = 0,      // Reels feed blocked until then
    val lastCheckIn: Int = 0,      // count at which the last check-in/limit prompt was shown
    val lastLimitShown: Int = -1,
    val warned: Boolean = false,
    val breaks: Int = 0,           // breaks taken today
)

sealed class Action {
    object None : Action()
    data class Warn(val left: Int) : Action()
    data class CheckIn(val count: Int) : Action()
    data class LimitReached(val count: Int, val limit: Int) : Action()
    /** Reels feed must not be watched. [untilMs] null means until local midnight. */
    data class Blocked(val reason: Reason, val untilMs: Long?) : Action()
    enum class Reason { HARD_LIMIT, BREAK, STUDY }
}

/** Pure decision logic for limits, check-ins, breaks and blocking. No Android types, fully unit-tested. */
object Policy {
    const val LIMIT_REPEAT = 10

    fun roll(s: PolicyState, day: String): PolicyState =
        if (s.day == day) s else PolicyState(day = day, breakUntil = s.breakUntil)

    /** Called whenever the user is inside the Reels feed. */
    fun gate(set: Settings, s: PolicyState, count: Int, now: Long, study: Boolean = false): Action = when {
        study -> Action.Blocked(Action.Reason.STUDY, null)
        now < s.breakUntil -> Action.Blocked(Action.Reason.BREAK, s.breakUntil)
        set.hardBlock && set.limit > 0 && count >= set.limit -> Action.Blocked(Action.Reason.HARD_LIMIT, null)
        else -> Action.None
    }

    /** Called right after a reel was counted. Returns what to show and the updated state. */
    fun onCounted(set: Settings, s: PolicyState, count: Int, now: Long, study: Boolean = false): Pair<Action, PolicyState> {
        gate(set, s, count, now, study).let { if (it is Action.Blocked) return it to s }
        val snoozed = now < s.snoozeUntil
        if (set.limit > 0 && count >= set.limit && !snoozed &&
            (s.lastLimitShown < 0 || count - s.lastLimitShown >= LIMIT_REPEAT)) {
            return Action.LimitReached(count, set.limit) to s.copy(lastLimitShown = count, lastCheckIn = count)
        }
        if (set.checkInEvery > 0 && !snoozed && count - s.lastCheckIn >= set.checkInEvery) {
            return Action.CheckIn(count) to s.copy(lastCheckIn = count)
        }
        if (set.limit > 0 && !s.warned && set.warnBefore > 0 && count < set.limit && count >= set.limit - set.warnBefore) {
            return Action.Warn(set.limit - count) to s.copy(warned = true)
        }
        return Action.None to s
    }

    fun snooze(set: Settings, s: PolicyState, count: Int, now: Long) =
        s.copy(snoozeUntil = now + set.snoozeMin * 60_000L, lastCheckIn = count, lastLimitShown = count)

    fun startBreak(set: Settings, s: PolicyState, now: Long) =
        s.copy(breakUntil = now + set.breakMin * 60_000L, breaks = s.breaks + 1)

    fun endBreakAndSnooze(s: PolicyState) = s.copy(breakUntil = 0, snoozeUntil = 0)
}
