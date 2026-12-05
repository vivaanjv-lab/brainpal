package dev.brainpal.lite.core

/** User-recorded check: watched [expected] distinct reels, app counted [counted]. */
data class TestRecord(val at: Long, val expected: Int, val counted: Int) {
    val diff: Int get() = counted - expected
}

object Accuracy {
    /** Counted in a test window; never negative (e.g. after a manual reset mid-test). */
    fun countedSince(baseline: Int, current: Int) = (current - baseline).coerceAtLeast(0)

    fun summary(rs: List<TestRecord>): String {
        if (rs.isEmpty()) return "No accuracy tests recorded yet."
        val exp = rs.sumOf { it.expected }; val cnt = rs.sumOf { it.counted }
        val over = rs.filter { it.diff > 0 }.sumOf { it.diff }; val under = rs.filter { it.diff < 0 }.sumOf { -it.diff }
        val exact = rs.count { it.diff == 0 }
        return "${rs.size} tests, $exact exact. Expected $exp, counted $cnt. Over-counted (false positives) $over, missed (false negatives) $under."
    }
}
