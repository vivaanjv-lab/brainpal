package dev.brainpal.lite.core

/** Persistence seam so the counter is JVM-testable. */
interface CounterStore {
    fun load(): CounterState
    fun save(s: CounterState)
}

/** One continuous stretch in the Reels feed. Closed when the user is away for more than [ReelCounter.SESSION_GAP_MS]. */
data class SessionRec(val start: Long, val end: Long, val count: Int, val feedMillis: Long)

/** Finished day, kept for history (max [ReelCounter.DAYS_KEPT]). */
data class DayRec(val day: String, val count: Int, val feedMillis: Long, val sessions: Int)

/** One counted reel for the debug log: time and the first 6 chars of its hash only (no readable content). */
data class CountEvent(val at: Long, val keyHash: String, val ambiguous: Boolean = false, val dwellMs: Long = 0)

data class CounterState(
    val day: String = "",
    val count: Int = 0,
    val history: List<String> = emptyList(),
    val feedMillis: Long = 0,
    val sessions: List<SessionRec> = emptyList(),   // today's sessions, last one may be still open
    val days: List<DayRec> = emptyList(),           // previous days, oldest first
    val log: List<CountEvent> = emptyList(),        // last [ReelCounter.LOG_KEPT] counted reels
    val adMarkers: Map<String, Int> = emptyMap(),   // which marker fired how many times (fixed label list, no private text)
    val adsSkipped: Int = 0,                        // sponsored reels seen today and NOT counted
)

/**
 * Turns a stream of detection results into counts of DISTINCT reels.
 * Rules: a reel must stay on screen >= [dwellMs]; the last [HISTORY] reels of the day are
 * remembered so scrolling back never recounts; comments/share sheet freeze everything;
 * leaving the Reels viewer resets the candidate (but not the history).
 */
class ReelCounter(
    private val store: CounterStore,
    private val dayOf: (Long) -> String,
    private val dwellMs: Long = 750,
    private val maxGapMs: Long = 5000,
) {
    companion object {
        const val HISTORY = 100          // reels remembered per day so scrolling far back never recounts
        const val SESSION_GAP_MS = 120_000L
        const val DAYS_KEPT = 90
        const val LOG_KEPT = 50
        /** Raw fingerprint must stay unchanged this long to count a reel that looks like one already seen (same creator, different text). */
        const val AMBIGUOUS_DWELL_MS = 3000L
    }

    private var state = store.load()
    private var candidate: String? = null
    private var candidateSince = 0L
    private var counted = false           // current candidate already counted
    private var lastKey: String? = null   // last accepted key (stays while same video plays)
    private var rawKey: String? = null    // latest raw fingerprint, to measure how long it stayed unchanged
    private var rawSince = 0L
    private var lastAdKey: String? = null
    private var lastScanAt = -1L
    private var lastWasFeed = false
    private var notFeedStreak = 0

    val count: Int get() = state.count
    val feedMillis: Long get() = state.feedMillis
    val snapshot: CounterState get() = state
    var lastEvent: String = "none"; private set

    private fun rollDay(now: Long) {
        val d = dayOf(now)
        if (state.day != d) {
            val archived = if (state.day.isNotEmpty() && (state.count > 0 || state.feedMillis > 0))
                (state.days + DayRec(state.day, state.count, state.feedMillis, state.sessions.size)).takeLast(DAYS_KEPT) else state.days
            state = CounterState(day = d, days = archived); lastAdKey = null
            candidate = null; lastKey = null; counted = false
        }
    }

    /** Feed one detection. Returns true if the count increased. */
    fun onResult(r: DetectResult, now: Long): Boolean {
        rollDay(now)
        when (r) {
            is DetectResult.Paused -> { notFeedStreak = 0; accrue(now); return false }
            is DetectResult.NotReel -> {
                // two consecutive non-feed reads before we call it left (tree can glitch mid-transition)
                notFeedStreak++
                if (notFeedStreak >= 2) { candidate = null; lastKey = null; rawKey = null; counted = false; lastWasFeed = false }
                lastScanAt = now
                return false
            }
            is DetectResult.Ad -> {
                notFeedStreak = 0; accrue(now)
                candidate = null; lastKey = null; rawKey = null; counted = false
                if (r.key != lastAdKey) { lastAdKey = r.key; state = state.copy(adsSkipped = state.adsSkipped + 1, adMarkers = state.adMarkers + (r.why to ((state.adMarkers[r.why] ?: 0) + 1))); lastEvent = "ad-skipped(${r.why})"; save() }
                return false
            }
            is DetectResult.NoKey -> { notFeedStreak = 0; accrue(now); return tick(now) }
            is DetectResult.Reel -> {
                notFeedStreak = 0
                accrue(now)
                val prev = lastKey
                lastAdKey = null
                if (r.key != rawKey) { rawKey = r.key; rawSince = now }
                val same = prev != null && InstagramRules.related(prev, r.key)
                if (!same) {
                    candidate = r.key; candidateSince = now; counted = false
                } else if (candidate != null && r.key.length > candidate!!.length) {
                    candidate = r.key // caption finished loading; keep the timer
                }
                // Same creator but a different, now STEADY fingerprint after we already counted: could be a second
                // reel from that creator (churning overlay text never stays steady). Re-open it as a candidate.
                if (same && prev != null && counted && !InstagramRules.sameReel(prev, r.key) &&
                    now - rawSince >= AMBIGUOUS_DWELL_MS && state.history.none { InstagramRules.sameReel(it, r.key) }) {
                    candidate = r.key; candidateSince = rawSince; counted = false; lastKey = r.key
                } else
                lastKey = if (same && prev != null) prev else r.key
                return tick(now)
            }
        }
    }

    private fun accrue(now: Long) {
        var add = 0L
        if (lastScanAt >= 0 && lastWasFeed) {
            val gap = now - lastScanAt
            if (gap in 1..maxGapMs) add = gap
        }
        touchSession(now, add)
        state = state.copy(feedMillis = state.feedMillis + add)
        lastWasFeed = true; lastScanAt = now
    }

    /** Open a new session if the last one ended more than SESSION_GAP_MS ago; extend the current one otherwise. */
    private fun touchSession(now: Long, addFeed: Long) {
        val ss = state.sessions
        val last = ss.lastOrNull()
        state = if (last == null || now - last.end > SESSION_GAP_MS)
            state.copy(sessions = ss + SessionRec(now, now, 0, 0))
        else state.copy(sessions = ss.dropLast(1) + last.copy(end = now, feedMillis = last.feedMillis + addFeed))
    }

    /** Re-check the dwell timer without a new screen read. Returns true if a reel was counted. */
    fun tick(now: Long): Boolean {
        val c = candidate ?: return false
        if (counted || now - candidateSince < dwellMs) return false
        counted = true
        if (state.history.any { InstagramRules.sameReel(it, c) }) { lastEvent = "revisit"; save(); return false }
        // Looks like a reel we already counted (same creator, or same text when no creator) but not identical:
        // either live/burned-in captions rewriting the text, or a real new reel from the same creator.
        // A real reel keeps a steady fingerprint; churning text does not. So wait for a steady one.
        val ambiguous = state.history.any { InstagramRules.related(it, c) }
        if (ambiguous && (rawKey == null || now - rawSince < AMBIGUOUS_DWELL_MS)) { counted = false; lastEvent = "ambiguous-wait"; return false }
        val ss = state.sessions
        val sessions = if (ss.isEmpty()) listOf(SessionRec(now, now, 1, 0)) else ss.dropLast(1) + ss.last().copy(count = ss.last().count + 1, end = maxOf(ss.last().end, now))
        state = state.copy(count = state.count + 1, history = (state.history + c).takeLast(HISTORY), sessions = sessions,
            log = (state.log + CountEvent(now, c, ambiguous, now - candidateSince)).takeLast(LOG_KEPT))
        lastEvent = "counted"
        save()
        return true
    }

    /** True while a candidate is waiting out its dwell time (service should schedule a tick). */
    fun pending(): Boolean = candidate != null && !counted

    private fun save() = store.save(state)
    fun flush() = store.save(state)
    fun reset(now: Long) { state = CounterState(day = dayOf(now), days = state.days); lastAdKey = null; candidate = null; lastKey = null; counted = false; store.save(state) }
}
