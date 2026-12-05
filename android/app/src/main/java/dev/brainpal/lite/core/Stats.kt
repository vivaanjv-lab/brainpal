package dev.brainpal.lite.core

import java.time.LocalDate

data class DayStat(val day: String, val count: Int, val feedMillis: Long, val sessions: Int, val breaks: Int)

data class Summary(
    val today: DayStat?,
    val last7: Int, val prev7: Int, val changePct: Int?,   // change of the last 7 calendar days vs the 7 before
    val last30: Int, val avg7: Double,
    val feed7Millis: Long, val breaks7: Int,
    val best: DayStat?,
    val avgSessionMillisToday: Long,
)

/** Offline statistics from the counter state and the break history. Pure, calendar-day based. */
object Stats {
    fun daily(s: CounterState, breaksByDay: Map<String, Int>, todayBreaks: Int): List<DayStat> {
        val past = s.days.map { DayStat(it.day, it.count, it.feedMillis, it.sessions, breaksByDay[it.day] ?: 0) }
        val today = if (s.day.isNotEmpty()) listOf(DayStat(s.day, s.count, s.feedMillis, s.sessions.size, todayBreaks)) else emptyList()
        return (past.filter { p -> today.none { it.day == p.day } } + today).sortedBy { it.day }
    }

    private fun d(s: String): LocalDate? = try { LocalDate.parse(s) } catch (_: Exception) { null }

    /** Days whose date lies in [end - (n-1), end]. */
    fun window(list: List<DayStat>, end: LocalDate, n: Int): List<DayStat> =
        list.filter { x -> d(x.day)?.let { !it.isAfter(end) && !it.isBefore(end.minusDays(n - 1L)) } == true }

    fun summary(list: List<DayStat>, todayStr: String): Summary {
        val end = d(todayStr) ?: return Summary(null, 0, 0, null, 0, 0.0, 0, 0, null, 0)
        val w7 = window(list, end, 7); val p7 = window(list, end.minusDays(7), 7); val w30 = window(list, end, 30)
        val l7 = w7.sumOf { it.count }; val pv = p7.sumOf { it.count }
        val today = list.firstOrNull { it.day == todayStr }
        return Summary(
            today, l7, pv, if (pv > 0) ((l7 - pv) * 100.0 / pv).toInt() else null,
            w30.sumOf { it.count }, l7 / 7.0, w7.sumOf { it.feedMillis }, w7.sumOf { it.breaks },
            w30.maxByOrNull { it.count }?.takeIf { it.count > 0 },
            today?.let { if (it.sessions > 0) it.feedMillis / it.sessions else 0 } ?: 0,
        )
    }

    /** Totals of consecutive 7-day buckets ending today, newest first. */
    fun weekly(list: List<DayStat>, todayStr: String, weeks: Int = 8): List<Pair<String, Int>> {
        val end = d(todayStr) ?: return emptyList()
        return (0 until weeks).map { i ->
            val e = end.minusDays(7L * i)
            "${e.minusDays(6)}..$e" to window(list, e, 7).sumOf { it.count }
        }
    }

    /** Totals per calendar month (yyyy-MM), newest first. */
    fun monthly(list: List<DayStat>, months: Int = 6): List<Pair<String, Int>> =
        list.groupBy { it.day.take(7) }.map { it.key to it.value.sumOf { x -> x.count } }.sortedByDescending { it.first }.take(months)

    fun fmt(ms: Long) = "${ms / 3_600_000}h ${ms / 60_000 % 60}m"

    private fun bar(v: Int, max: Int, width: Int = 20) = "#".repeat(if (max <= 0) 0 else (v * width + max - 1) / max)

    fun render(list: List<DayStat>, todayStr: String): String {
        val s = summary(list, todayStr); val sb = StringBuilder()
        sb.append("Today: ${s.today?.count ?: 0} reels, ${fmt(s.today?.feedMillis ?: 0)} in Reels, ${s.today?.sessions ?: 0} sessions")
        if ((s.today?.sessions ?: 0) > 0) sb.append(" (avg ${s.avgSessionMillisToday / 60000}m ${s.avgSessionMillisToday / 1000 % 60}s)")
        sb.append("\nLast 7 days: ${s.last7} reels (avg ${"%.1f".format(s.avg7)}/day), ${fmt(s.feed7Millis)} in Reels, ${s.breaks7} breaks\n")
        sb.append("Previous 7 days: ${s.prev7}")
        sb.append(s.changePct?.let { "  ->  change ${if (it > 0) "+" else ""}$it%" } ?: "  (no earlier data to compare)").append('\n')
        sb.append("Last 30 days: ${s.last30} reels")
        s.best?.let { sb.append(", busiest day ${it.day} (${it.count})") }
        sb.append("\n\nDaily (last 14 days with data):\n")
        val recent = list.takeLast(14); val mx = recent.maxOfOrNull { it.count } ?: 0
        recent.reversed().forEach { sb.append("${it.day.takeLast(5)} ${bar(it.count, mx).padEnd(20)} ${it.count}  ${fmt(it.feedMillis)}\n") }
        sb.append("\nWeekly (7-day buckets):\n")
        weekly(list, todayStr).let { w -> val m = w.maxOfOrNull { it.second } ?: 0; w.forEach { sb.append("${it.first.takeLast(11)} ${bar(it.second, m).padEnd(20)} ${it.second}\n") } }
        sb.append("\nMonthly:\n")
        monthly(list).let { m -> val mx2 = m.maxOfOrNull { it.second } ?: 0; m.forEach { sb.append("${it.first} ${bar(it.second, mx2).padEnd(20)} ${it.second}\n") } }
        return sb.toString()
    }
}
