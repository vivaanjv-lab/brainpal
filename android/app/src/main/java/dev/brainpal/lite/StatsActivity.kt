package dev.brainpal.lite

import android.app.Activity
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.brainpal.lite.core.Stats
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class StatsActivity : Activity() {
    private lateinit var tv: TextView
    private lateinit var usage: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        tv = TextView(this).apply { textSize = 13f; typeface = android.graphics.Typeface.MONOSPACE }
        usage = TextView(this).apply { textSize = 14f; setPadding(0, 24, 0, 8) }
        l.addView(usage)
        l.addView(Button(this).apply { text = "Grant usage access (optional)"; setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } })
        l.addView(tv)
        val sv = ScrollView(this).apply { addView(l) }
        sv.setOnApplyWindowInsetsListener { v, ins ->
            val t: Int; val bt: Int
            if (android.os.Build.VERSION.SDK_INT >= 30) { val i = ins.getInsets(WindowInsets.Type.systemBars()); t = i.top; bt = i.bottom }
            else { @Suppress("DEPRECATION") run { t = ins.systemWindowInsetTop; bt = ins.systemWindowInsetBottom } }
            v.setPadding(0, t, 0, bt); ins
        }
        setContentView(sv)
    }

    override fun onResume() {
        super.onResume()
        val prefs = PrefsStore(this)
        val s = prefs.load()
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val list = Stats.daily(s, prefs.breakHistory(), prefs.policy.breaks)
        tv.text = "Instagram Reels statistics (this phone only)\n\n" + Stats.render(list, today)
        usage.text = usageText()
    }

    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** Android's own foreground time for Instagram (all of Instagram, not only Reels). Needs usage access. */
    private fun usageText(): String {
        if (!hasUsageAccess()) return "Instagram total app time (Android usage stats): permission not granted."
        val um = getSystemService(android.content.Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val start = cal.timeInMillis; val end = System.currentTimeMillis()
        fun ig(from: Long, to: Long) = um.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, from, to)
            .filter { it.packageName == "com.instagram.android" }.sumOf { it.totalTimeInForeground }
        val today = ig(start, end); val week = ig(start - 6 * 86_400_000L, end)
        return "Instagram total app time (Android usage stats, whole app not only Reels): today ${today / 60000} min, last 7 days ${week / 60000} min."
    }
}
