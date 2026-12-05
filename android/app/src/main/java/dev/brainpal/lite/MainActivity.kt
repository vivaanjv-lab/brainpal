package dev.brainpal.lite

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.*
import java.io.File
import dev.brainpal.lite.core.*

class MainActivity : Activity() {
    private lateinit var prefs: PrefsStore
    private lateinit var info: TextView
    private lateinit var big: TextView
    private lateinit var lockInfo: TextView
    private lateinit var unlockBtn: Button
    private lateinit var cancelBtn: Button
    private lateinit var lockBtn: Button
    private val lockables = ArrayList<View>()
    private lateinit var clock: TrustedClock
    private val h = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable { override fun run() { render(); h.postDelayed(this, 1000) } }
    private val labels = listOf("reels-player", "home-feed", "profile", "comments-open", "direct-messages", "explore", "stories", "sponsored-reel", "other")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = PrefsStore(this)
        clock = TrustedClock(this, prefs)
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 48, 32, 32) }
        big = TextView(this).apply { textSize = 56f; setTypeface(typeface, android.graphics.Typeface.BOLD) }
        l.addView(big)
        info = TextView(this).apply { textSize = 16f }
        l.addView(info)
        fun btn(t: String, a: () -> Unit): Button = Button(this).apply { text = t; setOnClickListener { a() } }.also { l.addView(it) }
        btn("Statistics") { startActivity(Intent(this, StatsActivity::class.java)) }
        btn("1. Enable accessibility service") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("Reset today's count") {
            if (Lock.active(prefs.lock, clock.now())) { toast("Locked"); return@btn }
            val svc = ReelAccessibilityService.instance; if (svc != null) { svc.resetCounter(); toast("Reset") } else { PrefsStore(this).save(dev.brainpal.lite.core.CounterState()); toast("Reset") }
        }
        // ---- Study hours + commitment lock
        l.addView(TextView(this).apply { text = "\nStudy hours: Reels are blocked (rest of Instagram works)"; textSize = 16f })
        val sch = prefs.schedule
        val swStudy = Switch(this).apply { text = "Block Reels during study hours"; isChecked = sch.enabled }; l.addView(swStudy)
        val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dayBoxes = listOf("M", "T", "W", "T", "F", "S", "S").mapIndexed { i, n -> CheckBox(this).apply { text = n; isChecked = (i + 1) in sch.days }.also { dayRow.addView(it) } }
        l.addView(dayRow)
        fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)
        l.addView(TextView(this).apply { text = "From (HH:mm)" })
        val fFrom = EditText(this).apply { setText(hm(sch.startMin)); l.addView(this) }
        l.addView(TextView(this).apply { text = "Until (HH:mm, may be after midnight)" })
        val fTo = EditText(this).apply { setText(hm(sch.endMin)); l.addView(this) }
        fun parse(t: String): Int? { val p = t.trim().split(":"); val h = p.getOrNull(0)?.toIntOrNull(); val m = p.getOrNull(1)?.toIntOrNull(); return if (h != null && m != null && h in 0..23 && m in 0..59) h * 60 + m else null }
        btn("Save study hours") {
            val a = parse(fFrom.text.toString()); val b2 = parse(fTo.text.toString())
            if (a == null || b2 == null) { toast("Times must look like 09:00"); return@btn }
            if (Lock.active(prefs.lock, clock.now())) { toast("Locked"); return@btn }
            prefs.schedule = Schedule(swStudy.isChecked, dayBoxes.withIndex().filter { it.value.isChecked }.map { it.index + 1 }.toSet(), a, b2); toast("Saved")
        }.also { lockables += it }
        lockables += listOf(swStudy, fFrom, fTo) + dayBoxes
        lockInfo = TextView(this).apply { textSize = 15f; setPadding(0, 16, 0, 8) }; l.addView(lockInfo)
        l.addView(TextView(this).apply { text = "Lock for how many days" })
        val fDays = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText("7"); l.addView(this) }
        lockBtn = btn("Lock settings and study hours") {
            val d = fDays.text.toString().toIntOrNull() ?: 0
            if (d !in 1..365) { toast("Enter 1 to 365 days"); return@btn }
            android.app.AlertDialog.Builder(this).setTitle("Lock for $d days?")
                .setMessage("Until the lock ends you cannot change or switch off the limits, the study hours or the count reset, and the check-in Snooze button is hidden. To leave early you must request an unlock and wait 24 hours (you can cancel). Calls, messages and other apps are never affected. Phone settings can still remove this app; that is your emergency exit.")
                .setPositiveButton("Lock") { _, _ -> prefs.lock = Lock.lock(clock.now(), d * 86_400_000L); render() }
                .setNegativeButton("Cancel", null).show()
        }
        unlockBtn = btn("Request early unlock (24 h wait)") { prefs.lock = Lock.requestUnlock(prefs.lock, clock.now()); render() }
        cancelBtn = btn("Cancel unlock request") { prefs.lock = Lock.cancelUnlock(prefs.lock); render() }
        btn("Enable uninstall protection (device admin)") {
            startActivity(Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, android.content.ComponentName(this, AdminReceiver::class.java))
                .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Makes uninstalling BrainPal Lite take an extra step. It gives the app no control over your phone."))
        }
        l.addView(TextView(this).apply { text = "\nLimits and check-ins (0 = off). Tap Save settings after editing."; textSize = 16f })
        val cur = prefs.settings
        fun field(label: String, v: Int): EditText {
            l.addView(TextView(this).apply { text = label })
            return EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(v.toString()); l.addView(this) }
        }
        val fLimit = field("Daily limit (Reels per day)", cur.limit)
        val fWarn = field("Warn when this many Reels are left", cur.warnBefore)
        val fCheck = field("Check-in every N Reels", cur.checkInEvery)
        val swHard = Switch(this).apply { text = "Hard block Reels at the limit until midnight"; isChecked = cur.hardBlock }
        l.addView(swHard)
        val fSnooze = field("Snooze minutes", cur.snoozeMin)
        val fBreak = field("Break minutes", cur.breakMin)
        val fCd = field("Countdown seconds before Continue", cur.countdownSec)
        btn("Save settings") {
            fun n(e: EditText, d: Int) = (e.text.toString().toIntOrNull() ?: d).coerceIn(0, 100000)
            prefs.settings = Settings(n(fLimit, 0), n(fWarn, 5), n(fCheck, 0), swHard.isChecked, n(fSnooze, 15).coerceAtLeast(1), n(fBreak, 10).coerceAtLeast(1), n(fCd, 10).coerceAtMost(120))
            toast("Saved")
        }.also { lockables += it }
        lockables += listOf(fLimit, fWarn, fCheck, swHard, fSnooze, fBreak, fCd)
        btn("Take a break now (blocks Reels for the break time)") { val sv = ReelAccessibilityService.instance; if (sv != null) { sv.startBreakFromApp(); toast("Break started") } else toast("Service not running") }
        btn("End break and clear snooze") { ReelAccessibilityService.instance?.clearBreakAndSnooze(); toast("Cleared (not possible while locked)") }.also { lockables += it }
        btn("Preview check-in screen") { ReelAccessibilityService.instance?.previewCheckIn() ?: toast("Service not running") }
        btn("Test study block for 2 min (works while locked)") { ReelAccessibilityService.instance?.let { it.startStudyTest(); toast("Open Reels now: they should be blocked for 2 minutes") } ?: toast("Service not running") }
        btn("Preview block screen") { ReelAccessibilityService.instance?.previewBlocked() ?: toast("Service not running") }
        l.addView(TextView(this).apply { text = "\nAccuracy test: press Start, scroll N different Reels (scroll back / open comments too if you want to test that), press Stop, type how many different Reels you really watched." })
        btn("Start accuracy test") { prefs.testBaseline = PrefsStore(this).load().count; toast("Test started at count ${prefs.testBaseline}") }
        btn("Stop test and enter expected count") { stopTest() }
        btn("Clear accuracy results") { prefs.tests = emptyList(); toast("Cleared") }
        l.addView(TextView(this).apply { text = "\nDump mode (for sharing the Instagram node tree). Pick the screen you are about to open, turn dump mode ON, open that Instagram screen for a few seconds."; })
        val sp = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, labels)
            setSelection(labels.indexOf(prefs.screenLabel).coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { prefs.screenLabel = labels[pos] }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            } }
        l.addView(sp)
        val sw = Switch(this).apply { text = "Dump mode"; isChecked = prefs.dumpMode; setOnCheckedChangeListener { _, c -> prefs.dumpMode = c } }
        l.addView(sw)
        btn("Share node dump") { shareDump() }
        btn("Clear node dump") { Dumper.file(this).delete(); toast("Cleared") }
        val sv = ScrollView(this).apply { isFillViewport = false; clipToPadding = false; addView(l) }
        // Target SDK 35 draws edge-to-edge: pad by the status/navigation bars (and cutout) so nothing sits under them.
        sv.setOnApplyWindowInsetsListener { v, ins ->
            val top: Int; val bottom: Int
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val i = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                top = i.top; bottom = i.bottom
            } else { @Suppress("DEPRECATION") run { top = ins.systemWindowInsetTop; bottom = ins.systemWindowInsetBottom } }
            v.setPadding(0, top, 0, bottom)
            ins
        }
        setContentView(sv)
    }

    private fun stopTest() {
        if (prefs.testBaseline < 0) { toast("No test running"); return }
        val counted = Accuracy.countedSince(prefs.testBaseline, PrefsStore(this).load().count)
        val et = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER; hint = "Reels you really watched" }
        android.app.AlertDialog.Builder(this).setTitle("App counted $counted").setView(et)
            .setPositiveButton("Save") { _, _ ->
                val e = et.text.toString().toIntOrNull()
                if (e == null) toast("Enter a number") else {
                    prefs.tests = prefs.tests + TestRecord(System.currentTimeMillis(), e, counted); prefs.testBaseline = -1
                }
            }.setNegativeButton("Cancel test") { _, _ -> prefs.testBaseline = -1 }.show()
    }

    private fun fmt(ms: Long) = "${ms / 60000}m ${ms / 1000 % 60}s"
    private fun hhmm(t: Long) = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(t))

    private fun details(s: CounterState): String {
        val sb = StringBuilder()
        val pol = prefs.policy; val nowMs = System.currentTimeMillis()
        sb.append("\nBreaks taken today: ${pol.breaks}")
        if (nowMs < pol.breakUntil) sb.append(" | BREAK until ${hhmm(pol.breakUntil)}")
        if (nowMs < pol.snoozeUntil) sb.append(" | snoozed until ${hhmm(pol.snoozeUntil)}")
        sb.append("\n")
        sb.append("\nSponsored reels skipped today: ${s.adsSkipped}\n")
        if (s.adMarkers.isNotEmpty()) sb.append("  skipped because of: ${s.adMarkers.entries.joinToString(", ") { "${it.key} x${it.value}" }}\n")
        sb.append("Counted log (newest first; hashes only; dwell ms, A = needed steady text because it looked like an earlier reel):\n")
        s.log.takeLast(8).reversed().forEach { sb.append("  ${hhmm(it.at)} ${it.keyHash.take(26)} ${it.dwellMs}${if (it.ambiguous) " A" else ""}\n") }
        sb.append("\nSessions today (${s.sessions.size}):\n")
        s.sessions.takeLast(8).forEachIndexed { i, x -> sb.append("  ${hhmm(x.start)}-${hhmm(x.end)}: ${x.count} reels, ${fmt(x.feedMillis)}\n") }
        sb.append("\nPrevious days:\n")
        if (s.days.isEmpty()) sb.append("  none yet\n") else s.days.takeLast(14).reversed().forEach { sb.append("  ${it.day}: ${it.count} reels, ${fmt(it.feedMillis)}, ${it.sessions} sessions\n") }
        sb.append("\nAccuracy: ${Accuracy.summary(prefs.tests)}\n")
        prefs.tests.takeLast(5).reversed().forEach { sb.append("  expected ${it.expected}, counted ${it.counted}\n") }
        if (prefs.testBaseline >= 0) sb.append("TEST RUNNING (since count ${prefs.testBaseline}, counted so far ${Accuracy.countedSince(prefs.testBaseline, s.count)})\n")
        return sb.toString()
    }

    private fun shareDump() {
        val f: File = Dumper.file(this)
        if (!f.exists()) { toast("No dump yet"); return }
        val txt = f.readText().let { if (it.length > 120_000) it.takeLast(120_000) else it }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, txt).putExtra(Intent.EXTRA_SUBJECT, "BrainPal node dump"), "Share dump"))
    }

    private fun renderLock() {
        val now = clock.now(); val lk = prefs.lock; val active = Lock.active(lk, now)
        val df = java.text.SimpleDateFormat("EEE d MMM HH:mm", java.util.Locale.US)
        val admin = (getSystemService(DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager).isAdminActive(android.content.ComponentName(this, AdminReceiver::class.java))
        val sch = prefs.schedule
        val sb = StringBuilder()
        sb.append(if (active) "LOCKED until ${df.format(java.util.Date(Lock.endsAt(lk)))}. Settings and study hours are read-only.\n" else "Not locked.\n")
        if (active && lk.unlockAt > 0) sb.append("Early unlock requested: the lock ends ${df.format(java.util.Date(lk.unlockAt))} unless you cancel.\n")
        sb.append("Study hours: ${if (sch.enabled) "ON ${sch.days.sorted().joinToString(",")} %02d:%02d-%02d:%02d (1=Mon)".format(sch.startMin / 60, sch.startMin % 60, sch.endMin / 60, sch.endMin % 60) else "off"}\n")
        sb.append("Uninstall protection: ${if (admin) "on" else "off"}\n")
        if (active && ReelAccessibilityService.instance == null) sb.append("WARNING: the accessibility service is OFF, so blocking is NOT working. Turn it back on in Accessibility settings.\n")
        lockInfo.text = sb.toString()
        lockables.forEach { it.isEnabled = !active }
        lockBtn.isEnabled = !active
        unlockBtn.isEnabled = active && lk.unlockAt == 0L
        cancelBtn.isEnabled = active && lk.unlockAt > 0
    }

    private fun render() {
        renderLock()
        val s = PrefsStore(this).load()
        val on = ReelAccessibilityService.instance != null
        big.text = "${s.count}"
        info.text = "Reels counted today (${s.day})\n\nService running: $on\nTime in Reels feed: ${s.feedMillis / 1000}s\nLast detection: ${prefs.lastDetect}\nDump file: ${Dumper.file(this).let { if (it.exists()) it.length().toString() + " bytes" else "none" }}" + details(s)
    }
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    override fun onResume() { super.onResume(); h.post(refresh) }
    override fun onPause() { super.onPause(); h.removeCallbacks(refresh) }
}
