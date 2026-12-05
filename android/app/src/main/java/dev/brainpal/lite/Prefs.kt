package dev.brainpal.lite

import android.content.Context
import dev.brainpal.lite.core.*
import dev.brainpal.lite.core.CounterStore
import org.json.JSONArray
import org.json.JSONObject

class PrefsStore(ctx: Context) : CounterStore {
    private val sp = ctx.applicationContext.getSharedPreferences("counter", Context.MODE_PRIVATE)
    override fun load(): CounterState {
        val j = try { JSONObject(sp.getString("state", "{}")!!) } catch (_: Exception) { JSONObject() }
        val h = j.optJSONArray("history") ?: JSONArray()
        fun <T> arr(k: String, f: (JSONObject) -> T): List<T> = j.optJSONArray(k)?.let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } } ?: emptyList()
        return CounterState(j.optString("day"), j.optInt("count"), (0 until h.length()).map { h.getString(it) }, j.optLong("feedMillis"),
            arr("sessions") { SessionRec(it.getLong("s"), it.getLong("e"), it.getInt("c"), it.getLong("f")) },
            arr("days") { DayRec(it.getString("d"), it.getInt("c"), it.getLong("f"), it.getInt("n")) },
            arr("log") { CountEvent(it.getLong("t"), it.getString("k"), it.optBoolean("a"), it.optLong("w")) }, adsSkipped = j.optInt("ads"), adMarkers = j.optJSONObject("adm")?.let { o -> o.keys().asSequence().associateWith { o.getInt(it) } } ?: emptyMap())
    }
    override fun save(s: CounterState) {
        val j = JSONObject().put("day", s.day).put("count", s.count).put("history", JSONArray(s.history)).put("feedMillis", s.feedMillis).put("ads", s.adsSkipped).put("adm", JSONObject(s.adMarkers as Map<*, *>))
            .put("sessions", JSONArray(s.sessions.map { JSONObject().put("s", it.start).put("e", it.end).put("c", it.count).put("f", it.feedMillis) }))
            .put("days", JSONArray(s.days.map { JSONObject().put("d", it.day).put("c", it.count).put("f", it.feedMillis).put("n", it.sessions) }))
            .put("log", JSONArray(s.log.map { JSONObject().put("t", it.at).put("k", it.keyHash).put("a", it.ambiguous).put("w", it.dwellMs) }))
        sp.edit().putString("state", j.toString()).apply()
    }
    /** Count at the moment the user pressed "Start accuracy test"; -1 = no test running. */
    var testBaseline: Int
        get() = sp.getInt("testBase", -1); set(v) { sp.edit().putInt("testBase", v).apply() }
    var tests: List<TestRecord>
        get() = try { JSONArray(sp.getString("tests", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> TestRecord(o.getLong("t"), o.getInt("e"), o.getInt("c")) } } } } catch (_: Exception) { emptyList() }
        set(v) { sp.edit().putString("tests", JSONArray(v.takeLast(50).map { JSONObject().put("t", it.at).put("e", it.expected).put("c", it.counted) }).toString()).apply() }
    var settings: Settings
        get() = try { JSONObject(sp.getString("settings", "{}")!!).let { j -> val d = Settings(); Settings(j.optInt("limit", d.limit), j.optInt("warn", d.warnBefore), j.optInt("ci", d.checkInEvery), j.optBoolean("hard", d.hardBlock), j.optInt("snooze", d.snoozeMin), j.optInt("brk", d.breakMin), j.optInt("cd", d.countdownSec)) } } catch (_: Exception) { Settings() }
        set(v) { sp.edit().putString("settings", JSONObject().put("limit", v.limit).put("warn", v.warnBefore).put("ci", v.checkInEvery).put("hard", v.hardBlock).put("snooze", v.snoozeMin).put("brk", v.breakMin).put("cd", v.countdownSec).toString()).apply() }
    var policy: PolicyState
        get() = try { JSONObject(sp.getString("policy", "{}")!!).let { j -> PolicyState(j.optString("day"), j.optLong("snz"), j.optLong("brk"), j.optInt("lci"), j.optInt("lls", -1), j.optBoolean("w"), j.optInt("n")) } } catch (_: Exception) { PolicyState() }
        set(v) { sp.edit().putString("policy", JSONObject().put("day", v.day).put("snz", v.snoozeUntil).put("brk", v.breakUntil).put("lci", v.lastCheckIn).put("lls", v.lastLimitShown).put("w", v.warned).put("n", v.breaks).toString()).apply() }
    /** Breaks taken per past day (yyyy-MM-dd), for statistics. */
    fun breakHistory(): Map<String, Int> = try { JSONObject(sp.getString("breakHist", "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getInt(it) } } } catch (_: Exception) { emptyMap() }
    fun recordBreaks(day: String, n: Int) {
        val m = (breakHistory() + (day to n)).toSortedMap().entries.toList().takeLast(120)
        sp.edit().putString("breakHist", JSONObject(m.associate { it.key to it.value }).toString()).apply()
    }
    var schedule: Schedule
        get() = try { JSONObject(sp.getString("schedule", "{}")!!).let { j -> Schedule(j.optBoolean("on"), (j.optString("days", "")).split(',').mapNotNull { it.toIntOrNull() }.toSet(), j.optInt("s", 540), j.optInt("e", 1080)) } } catch (_: Exception) { Schedule() }
        set(v) { sp.edit().putString("schedule", JSONObject().put("on", v.enabled).put("days", v.days.sorted().joinToString(",")).put("s", v.startMin).put("e", v.endMin).toString()).apply() }
    var lock: LockState
        get() = LockState(sp.getLong("lockUntil", 0), sp.getLong("unlockAt", 0), sp.getLong("lockSince", 0))
        set(v) { sp.edit().putLong("lockUntil", v.lockedUntil).putLong("unlockAt", v.unlockAt).putLong("lockSince", v.lockedSince).apply() }
    var clockState: List<Long>
        get() = (0 until 4).map { sp.getLong("clk$it", 0) }
        set(v) { sp.edit().apply { v.forEachIndexed { i, x -> putLong("clk$i", x) } }.apply() }
    /** Wall-clock time when the accessibility service was last switched off; 0 = running. */
    var svcDownSince: Long
        get() = sp.getLong("svcDown", 0); set(v) { sp.edit().putLong("svcDown", v).apply() }
    var dumpMode: Boolean
        get() = sp.getBoolean("dump", false); set(v) { sp.edit().putBoolean("dump", v).apply() }
    var screenLabel: String
        get() = sp.getString("label", "unlabelled")!!; set(v) { sp.edit().putString("label", v).apply() }
    var lastDetect: String
        get() = sp.getString("lastDetect", "-")!!; set(v) { sp.edit().putString("lastDetect", v).apply() }
}

/** Clock that ignores the user changing the phone time (see ClockGuard). */
class TrustedClock(private val ctx: Context, private val prefs: PrefsStore = PrefsStore(ctx)) {
    fun now(): Long {
        val st = prefs.clockState
        val g = ClockGuard(st[0], st[1], st[2], st[3])
        val boot = try { android.provider.Settings.Global.getInt(ctx.contentResolver, "boot_count") .toLong() } catch (_: Exception) { 0L }
        val t = g.now(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime(), boot)
        prefs.clockState = g.state
        return t
    }
}
