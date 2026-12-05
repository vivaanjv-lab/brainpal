package dev.brainpal.lite

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import dev.brainpal.lite.core.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ReelAccessibilityService : AccessibilityService() {
    private lateinit var prefs: PrefsStore
    private lateinit var counter: ReelCounter
    private val handler = Handler(Looper.getMainLooper())
    private var lastScan = 0L
    private var lastDump = 0L
    private var scanQueued = false
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US) // device local time zone; rolls at local midnight

    private lateinit var overlay: Overlay
    private lateinit var clock: TrustedClock

    private val rescan = Runnable { scanQueued = false; scan("timer") }

    override fun onServiceConnected() {
        prefs = PrefsStore(this)
        clock = TrustedClock(this, prefs)
        prefs.svcDownSince = 0
        counter = ReelCounter(prefs, { dayFmt.format(Date(it)) })
        overlay = Overlay(this)
        instance = this
        Log.i(TAG, "connected")
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null) return
        val pkg = e.packageName?.toString()
        if (pkg != InstagramRules.PKG) {
            // Left Instagram: drop any overlay. Our own overlay window and system UI events must not do that.
            if (pkg != null && pkg != packageName && pkg != "com.android.systemui") { inIg = false; if (overlay.showing) overlay.hide() }
            return
        }
        // Events are only a trigger, never counted directly.
        inIg = true
        if (blockingNow() && !guardOn) { guardOn = true; handler.postDelayed(guardRun, 1000) }
        val now = SystemClock.elapsedRealtime()
        val entry = e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (entry || now - lastScan >= SCAN_THROTTLE_MS) scan(AccessibilityEvent.eventTypeToString(e.eventType))
        else if (!scanQueued) { scanQueued = true; handler.postDelayed(rescan, SCAN_THROTTLE_MS) }
    }

    private fun scan(trigger: String) {
        val now = SystemClock.elapsedRealtime()
        lastScan = now
        val root = rootInActiveWindow ?: return
        if (root.packageName != InstagramRules.PKG) { counter.onResult(DetectResult.NotReel, clock.now()); return }
        val dm = resources.displayMetrics
        val result = try { InstagramRules.detect(AndroidNode(root), dm.widthPixels, dm.heightPixels) } catch (e: Exception) { Log.w(TAG, "detect failed", e); return }
        val wall = clock.now()
        // The counter uses a monotonic clock for dwell; day roll uses wall time via dayOf(now) so feed the wall clock.
        val inFeed = result is DetectResult.Reel || result is DetectResult.Paused || result is DetectResult.NoKey || result is DetectResult.Ad
        val set = prefs.settings
        val oldPol = prefs.policy
        val pol = Policy.roll(oldPol, dayFmt.format(Date(wall)))
        if (pol != oldPol) { if (oldPol.day.isNotEmpty() && oldPol.breaks > 0) prefs.recordBreaks(oldPol.day, oldPol.breaks); prefs.policy = pol }
        if (inFeed) {
            hideDebounce.reelSeen()
            val g = Policy.gate(set, pol, counter.count, wall, studyNow(wall))
            if (g is Action.Blocked) {
                counter.onResult(DetectResult.Paused, wall) // time still passes in the feed but nothing is counted
                showBlocked(g)
                return
            } else { escalation.reset(); if (overlay.kind == Overlay.Kind.BLOCKED) overlay.hide() }
        } else if (overlay.kind == Overlay.Kind.BLOCKED) {
            // Debounce: keep the block screen up through brief NotReel frames; hide only after 1.5 s of continuous non-Reel screens.
            if (hideDebounce.notReel(now)) { overlay.hide(); escalation.reset() }
        }
        // while a check-in/limit prompt is up, nothing is counted
        if (overlay.kind == Overlay.Kind.CHECK_IN || overlay.kind == Overlay.Kind.LIMIT) return
        val inc = counter.onResult(result, wall)
        prefs.lastDetect = "$trigger: " + when (result) {
            is DetectResult.Reel -> "Reel ${result.key.take(20)}"; is DetectResult.Ad -> "AD ${result.why}"; else -> result::class.simpleName ?: "?"
        } + " | " + counter.lastEvent
        if (BuildConfig.DEBUG && result is DetectResult.Reel) Log.v(TAG, "scan ${result.label}")
        if (inc) { Log.d(TAG, "counted -> ${counter.count}"); afterCount(wall) }
        if (counter.pending()) { handler.removeCallbacks(tickRun); handler.postDelayed(tickRun, 800) }
        if (prefs.dumpMode && now - lastDump > DUMP_INTERVAL_MS) {
            lastDump = now
            try { Dumper.snapshot(this, root, prefs.screenLabel, trigger) } catch (e: Exception) { Log.w(TAG, "dump failed", e) }
        }
    }

    private val tickRun = Runnable {
        val now = clock.now()
        if (overlay.showing && overlay.kind != Overlay.Kind.BLOCKED) return@Runnable
        if (counter.tick(now)) { Log.d(TAG, "counted (timer) -> ${counter.count}"); afterCount(now) }
        scan("dwell")
    }

    private fun afterCount(now: Long) {
        val set = prefs.settings
        val (act, st) = Policy.onCounted(set, Policy.roll(prefs.policy, dayFmt.format(Date(now))), counter.count, now, studyNow(now))
        prefs.policy = st
        when (act) {
            is Action.Warn -> android.widget.Toast.makeText(this, "${act.left} Reels left today", android.widget.Toast.LENGTH_LONG).show()
            is Action.CheckIn -> overlay.showCheckIn(act.count, null, set, ::stopScrolling, {}, ::snoozeNow, ::breakNow, !locked(now))
            is Action.LimitReached -> overlay.showCheckIn(act.count, act.limit, set, ::stopScrolling, {}, ::snoozeNow, ::breakNow, !locked(now))
            is Action.Blocked -> showBlocked(act)
            Action.None -> {}
        }
    }

    private fun showBlocked(a: Action.Blocked) {
        val msg = when (a.reason) {
            Action.Reason.HARD_LIMIT -> "You reached your daily limit of ${prefs.settings.limit} Reels. Reels unlock at midnight."
            Action.Reason.STUDY -> "Study hours: Reels are blocked right now. Everything else in Instagram still works."
            Action.Reason.BREAK -> "Break until ${java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(Date(a.untilMs ?: 0))}."
        }
        val t = SystemClock.elapsedRealtime()
        when (escalation.next(t)) {
            dev.brainpal.lite.core.Escalation.Step.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            dev.brainpal.lite.core.Escalation.Step.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            dev.brainpal.lite.core.Escalation.Step.ACTIVITY -> try { startActivity(android.content.Intent(this, BlockActivity::class.java).putExtra("msg", msg).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { Log.w(TAG, "block activity failed", e) }
            else -> {}
        }
        overlay.showBlocked(msg, { performGlobalAction(GLOBAL_ACTION_BACK) }, { performGlobalAction(GLOBAL_ACTION_HOME) })
    }

    private fun stopScrolling() { performGlobalAction(GLOBAL_ACTION_HOME) }
    private fun snoozeNow() { if (locked(clock.now())) return; prefs.policy = Policy.snooze(prefs.settings, prefs.policy, counter.count, clock.now()) }
    private fun breakNow() { prefs.policy = Policy.startBreak(prefs.settings, prefs.policy, clock.now()); performGlobalAction(GLOBAL_ACTION_HOME) }

    /** Called from the app screen. */
    fun startBreakFromApp() { prefs.policy = Policy.startBreak(prefs.settings, prefs.policy, clock.now()) }
    fun clearBreakAndSnooze() { if (locked(clock.now())) return; prefs.policy = Policy.endBreakAndSnooze(prefs.policy); overlay.hide() }
    fun previewCheckIn() { overlay.showCheckIn(counter.count, null, prefs.settings, { overlay.hide() }, {}, {}, {}) }
    fun previewBlocked() { overlay.showBlocked("Preview of the block screen.", { overlay.hide() }, { overlay.hide() }) }

    fun resetCounter() { counter.reset(clock.now()) }

    override fun onUnbind(intent: android.content.Intent?): Boolean { prefs.svcDownSince = clock.now(); return super.onUnbind(intent) }

    private fun locked(now: Long) = Lock.active(prefs.lock, now)
    private val hideDebounce = dev.brainpal.lite.core.HideDebounce()
    private val escalation = dev.brainpal.lite.core.Escalation()
    @Volatile private var inIg = false
    private var guardOn = false
    private fun blockingNow(): Boolean { val w = clock.now(); return Policy.gate(prefs.settings, prefs.policy, counter.count, w, studyNow(w)) is Action.Blocked }
    /** While a block applies and Instagram is in front, re-scan every second so re-entering Reels is caught even if no event fires. */
    private val guardRun: Runnable = Runnable {
        if (inIg && blockingNow()) { scan("guard"); handler.postDelayed(guardRun, 1000) } else guardOn = false
    }
    @Volatile private var testStudyUntil = 0L
    fun startStudyTest() { testStudyUntil = clock.now() + 120_000L }
    private fun studyNow(now: Long): Boolean {
        if (now < testStudyUntil) return true
        val c = java.util.Calendar.getInstance().apply { timeInMillis = now }
        val dow = ((c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7) + 1   // Mon=1..Sun=7
        return Lock.inWindow(prefs.schedule, dow, c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE))
    }

    override fun onInterrupt() { if (::counter.isInitialized) counter.flush() }
    override fun onDestroy() { if (::counter.isInitialized) counter.flush(); if (::overlay.isInitialized) overlay.hide(); instance = null; super.onDestroy() }

    companion object {
        const val TAG = "BrainPalLite"
        const val SCAN_THROTTLE_MS = 250L
        const val DUMP_INTERVAL_MS = 2000L
        @Volatile var instance: ReelAccessibilityService? = null
    }
}
