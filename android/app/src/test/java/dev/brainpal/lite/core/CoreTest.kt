package dev.brainpal.lite.core

import org.junit.Assert.*
import org.junit.Test

/** SYNTHETIC trees: shaped after AntiDoom's documented Instagram layout, NOT dumped from a real Instagram install. */
class FakeNode(
    override val viewId: String? = null, override val text: String? = null,
    override val contentDescription: String? = null, override val isVisible: Boolean = true,
    override val centerX: Int = 540, override val centerY: Int = 1000,
    override val children: List<UiNode> = emptyList(),
) : UiNode

class MemStore : CounterStore {
    var s = CounterState(); override fun load() = s; override fun save(s: CounterState) { this.s = s }
}

fun reel(creator: String, caption: String, extra: List<UiNode> = emptyList(), likes: String = "1,204") = FakeNode(
    viewId = "android:id/content", children = listOf(FakeNode(
        viewId = InstagramRules.PAGER_ID, children = listOf(
            FakeNode(contentDescription = "Reel by $creator. Double tap to play or pause"),
            FakeNode(text = caption),
            FakeNode(contentDescription = "Like number is $likes"),
            FakeNode(contentDescription = "Share"),
            // neighbour page, off-screen
            FakeNode(text = "NEXT VIDEO CAPTION that is off screen entirely", centerY = 2600),
        ) + extra)))

val WORDS = listOf("zero","apple","river","mountain","guitar","coffee","pixel","ocean","bridge","candle","falcon","harbor","jungle","kettle","lantern","meadow","nectar","orchid","pepper","quartz","rocket")

class CoreTest {
    private val W = 1080; private val H = 2400
    private fun det(n: UiNode) = InstagramRules.detect(n, W, H)
    private fun counter(store: MemStore = MemStore()) = ReelCounter(store, { "d1" })

    @Test fun detectsReelAndIgnoresNeighbourPage() {
        val r = det(reel("alice_w", "Sunrise hike at the ridge, so worth it #hike")) as DetectResult.Reel
        assertFalse(r.label.contains("next video"))
        assertTrue(r.label.startsWith("@alice_w|"))
    }

    @Test fun likeCountChangeDoesNotChangeFingerprint() {
        val a = det(reel("alice_w", "Sunrise hike at the ridge, so worth it", likes = "1,204")) as DetectResult.Reel
        val b = det(reel("alice_w", "Sunrise hike at the ridge, so worth it", likes = "1,205")) as DetectResult.Reel
        assertEquals(a.key, b.key)
    }

    @Test fun homeFeedAndDmsAreNotReels() {
        val home = FakeNode(viewId = "com.instagram.android:id/refreshable_container", children = listOf(FakeNode(text = "A long post caption on the home feed here")))
        assertEquals(DetectResult.NotReel, det(home))
    }

    @Test fun invisiblePagerIsNotReel() {
        val n = FakeNode(children = listOf(FakeNode(viewId = InstagramRules.PAGER_ID, isVisible = false)))
        assertEquals(DetectResult.NotReel, det(n))
    }

    @Test fun commentsSheetPauses() {
        val n = reel("alice_w", "Sunrise hike at the ridge", extra = listOf(FakeNode(viewId = "com.instagram.android:id/layout_comment_thread_edittext")))
        assertEquals(DetectResult.Paused, det(n))
    }

    @Test fun watchTwentyDistinctReelsCountsTwenty() {
        val c = counter(); var t = 1000L
        for (i in 1..20) {
            val r = det(reel("creator$i", "${WORDS[i]} ${WORDS[(i * 7) % 20 + 1]} story about something interesting"))
            c.onResult(r, t); t += 900; c.tick(t); c.onResult(r, t); t += 300
        }
        assertEquals(20, c.count)
    }

    @Test fun quickFlickNotCounted() {
        val c = counter(); var t = 1000L
        for (i in 1..5) { c.onResult(det(reel("c$i", "${WORDS[i]} flicked past caption with text")), t); t += 300; c.tick(t) }
        assertEquals(0, c.count)
    }

    @Test fun repeatedScanEventsOfSameReelCountOnce() {
        val c = counter(); var t = 0L
        val r = det(reel("bob", "Same reel scanned many times over"))
        repeat(30) { c.onResult(r, t); t += 100 }
        assertEquals(1, c.count)
    }

    @Test fun scrollingBackDoesNotRecount() {
        val c = counter(); var t = 0L
        val a = det(reel("a", "First reel caption is this one")); val b = det(reel("b", "Second reel caption is this one"))
        for (r in listOf(a, b, a, b, a)) { c.onResult(r, t); t += 1000; c.onResult(r, t); t += 100 }
        assertEquals(2, c.count)
    }

    @Test fun commentScrollingDoesNotCountOrMoveBaseline() {
        val c = counter(); var t = 0L
        val a = det(reel("a", "First reel caption is this one"))
        c.onResult(a, t); t += 1000; c.onResult(a, t)
        val paused = det(reel("a", "First reel caption is this one", extra = listOf(FakeNode(viewId = "com.instagram.android:id/bottom_sheet_container"))))
        repeat(10) { t += 500; c.onResult(paused, t) }
        t += 500; c.onResult(a, t); t += 1000; c.onResult(a, t)
        assertEquals(1, c.count)
    }

    @Test fun leavingToDmAndReturningToSameReelDoesNotRecount() {
        val c = counter(); var t = 0L
        val a = det(reel("a", "First reel caption is this one"))
        c.onResult(a, t); t += 1000; c.onResult(a, t)
        val dm = det(FakeNode(children = listOf(FakeNode(text = "Messages"))))
        c.onResult(dm, t + 100); c.onResult(dm, t + 200)
        t += 5000; c.onResult(a, t); t += 1000; c.onResult(a, t)
        assertEquals(1, c.count)
    }

    @Test fun captionLoadingLateIsSameReel() {
        val c = counter(); var t = 0L
        val early = FakeNode(children = listOf(FakeNode(viewId = InstagramRules.PAGER_ID, children = listOf(FakeNode(contentDescription = "Reel by dana. Double tap to play or pause")))))
        c.onResult(det(early), t); t += 400
        c.onResult(det(reel("dana", "Caption finally loaded for this reel")), t); t += 600
        c.onResult(det(reel("dana", "Caption finally loaded for this reel")), t)
        assertEquals(1, c.count)
    }

    @Test fun persistsAndRestoresAcrossProcessRestart() {
        val store = MemStore(); var t = 0L
        val c1 = counter(store); val a = det(reel("a", "First reel caption is this one"))
        c1.onResult(a, t); t += 1000; c1.onResult(a, t)
        val c2 = counter(store) // "restart"
        assertEquals(1, c2.count)
        c2.onResult(a, t + 5000); c2.onResult(a, t + 6000)
        assertEquals(1, c2.count) // history survives restart
    }

    @Test fun resetsAtLocalMidnight() {
        var day = "d1"; val c = ReelCounter(MemStore(), { day }); var t = 0L
        val a = det(reel("a", "First reel caption is this one"))
        c.onResult(a, t); t += 1000; c.onResult(a, t); assertEquals(1, c.count)
        day = "d2"; t += 1000; c.onResult(a, t); t += 1000; c.onResult(a, t)
        assertEquals(1, c.count) // new day, same reel counts again from 0
    }

    @Test fun feedTimeAccruesOnlyInReels() {
        val c = counter(); var t = 0L
        val a = det(reel("a", "First reel caption is this one"))
        repeat(5) { c.onResult(a, t); t += 1000 }
        assertEquals(4000L, c.feedMillis)
    }

    @Test fun handlesLabelsOnlyScreenAsNoKey() {
        val n = FakeNode(children = listOf(FakeNode(viewId = InstagramRules.PAGER_ID, children = listOf(FakeNode(contentDescription = "Like"), FakeNode(contentDescription = "Share")))))
        assertEquals(DetectResult.NoKey, det(n))
    }
}

class Phase2Test {
    private val W = 1080; private val H = 2400
    private fun det(n: UiNode) = InstagramRules.detect(n, W, H)
    private fun r(i: Int) = det(reel("cr$i", "${WORDS[i]} ${WORDS[(i * 7) % 20 + 1]} story about something interesting"))
    private fun watch(c: ReelCounter, i: Int, t: Long): Long { c.onResult(r(i), t); c.onResult(r(i), t + 1000); return t + 1200 }

    @Test fun sessionSplitsAfterTwoMinutesAway() {
        val c = ReelCounter(MemStore(), { "d1" }); var t = 0L
        t = watch(c, 1, t); t = watch(c, 2, t)
        c.onResult(DetectResult.NotReel, t + 1000); c.onResult(DetectResult.NotReel, t + 2000)
        t += 3 * 60_000; t = watch(c, 3, t)
        val s = c.snapshot.sessions
        assertEquals(2, s.size); assertEquals(2, s[0].count); assertEquals(1, s[1].count)
        assertEquals(c.snapshot.count, s.sumOf { it.count })
    }

    @Test fun shortAwayStaysSameSession() {
        val c = ReelCounter(MemStore(), { "d1" }); var t = 0L
        t = watch(c, 1, t)
        c.onResult(DetectResult.NotReel, t + 1000); c.onResult(DetectResult.NotReel, t + 2000)
        t += 60_000; t = watch(c, 2, t)
        assertEquals(1, c.snapshot.sessions.size); assertEquals(2, c.snapshot.sessions[0].count)
    }

    @Test fun sessionFeedTimeMatchesDailyFeedTime() {
        val c = ReelCounter(MemStore(), { "d1" }); var t = 0L
        repeat(6) { t = watch(c, it + 1, t) }
        assertEquals(c.feedMillis, c.snapshot.sessions.sumOf { it.feedMillis })
    }

    @Test fun commentsTimeCountsAsFeedTime() {
        val c = ReelCounter(MemStore(), { "d1" })
        val a = r(1); val p = det(reel("cr1", "x", extra = listOf(FakeNode(viewId = "com.instagram.android:id/bottom_sheet_container"))))
        c.onResult(a, 0); c.onResult(p, 2000); c.onResult(p, 4000)
        assertEquals(4000L, c.feedMillis)
    }

    @Test fun dayRollArchivesPreviousDay() {
        var day = "d1"; val c = ReelCounter(MemStore(), { day }); var t = 0L
        t = watch(c, 1, t); t = watch(c, 2, t)
        day = "d2"; t = watch(c, 3, t)
        val s = c.snapshot
        assertEquals(1, s.count); assertEquals(1, s.days.size)
        assertEquals(DayRec("d1", 2, s.days[0].feedMillis, 1), s.days[0])
        assertEquals(1, s.sessions.size)
    }

    @Test fun sessionsAndDaysSurviveRestart() {
        val st = MemStore(); var day = "d1"; val c = ReelCounter(st, { day }); var t = 0L
        t = watch(c, 1, t); day = "d2"; t = watch(c, 2, t)
        val c2 = ReelCounter(st, { day })
        assertEquals(1, c2.snapshot.days.size); assertEquals(1, c2.snapshot.sessions.size); assertEquals(1, c2.count)
    }

    @Test fun historyHoldsHundredSoFarScrollBackNeverRecounts() {
        val c = ReelCounter(MemStore(), { "d1" }); var t = 0L
        fun rr(i: Int) = det(reel("user$i", "caption about topic number ${"abcdefghij"[i % 10]}${"klmnopqrst"[i / 10 % 10]}${"uvwxyzabcd"[i / 100]} reel"))
        for (i in 0 until 60) { c.onResult(rr(i), t); t += 1000; c.onResult(rr(i), t); t += 100 }
        assertEquals(60, c.count)
        for (i in 59 downTo 0) { c.onResult(rr(i), t); t += 1000; c.onResult(rr(i), t); t += 100 }
        assertEquals(60, c.count)
    }

    @Test fun logKeepsHashesOnly() {
        val c = ReelCounter(MemStore(), { "d1" }); watch(c, 1, 0)
        assertEquals(1, c.snapshot.log.size)
        assertFalse(c.snapshot.log[0].keyHash.contains("cr1"))
    }

    @Test fun accuracySummary() {
        val rs = listOf(TestRecord(0, 20, 20), TestRecord(0, 20, 22), TestRecord(0, 10, 9))
        assertEquals(3, rs.size)
        assertTrue(Accuracy.summary(rs).contains("1 exact")); assertTrue(Accuracy.summary(rs).contains("Over-counted (false positives) 2"))
        assertTrue(Accuracy.summary(rs).contains("missed (false negatives) 1"))
        assertEquals(0, Accuracy.countedSince(5, 3)); assertEquals(7, Accuracy.countedSince(5, 12))
    }
}

class Phase2FixTest {
    private val W = 1080; private val H = 2400
    private fun det(n: UiNode) = InstagramRules.detect(n, W, H)
    private fun ad(creator: String, caption: String, marker: String = "Sponsored") =
        det(reel(creator, caption, extra = listOf(FakeNode(text = marker))))

    @Test fun sponsoredReelNotCountedAndNotedOnce() {
        val c = ReelCounter(MemStore(), { "d1" }); var t = 0L
        val a = ad("brandx", "Buy our amazing product today with discount")
        assertTrue(a is DetectResult.Ad)
        repeat(30) { c.onResult(a, t); t += 200 }
        assertEquals(0, c.count); assertEquals(1, c.snapshot.adsSkipped)
    }

    @Test fun ctaButtonAlsoMarksAd() {
        assertTrue(det(reel("brandx", "Something about our new app launch", extra = listOf(FakeNode(text = "Learn more", centerY = 2100)))) is DetectResult.Ad)
    }

    @Test fun paidPartnershipIsStillCounted() {
        val r = det(reel("creator1", "Review of my favourite gadget this month", extra = listOf(FakeNode(text = "Paid partnership with brandx"))))
        assertTrue(r is DetectResult.Reel)
    }

    @Test fun reelsAroundAnAdCountCorrectly() {
        val c = ReelCounter(MemStore(), { "d1" }); var t = 0L
        fun w(r: DetectResult) { c.onResult(r, t); t += 1000; c.onResult(r, t); t += 100 }
        w(det(reel("a1", "First normal reel about the river walk")))
        w(ad("brandx", "Buy our amazing product today with discount"))
        w(det(reel("b1", "Second normal reel about guitar practice")))
        w(ad("brandy", "Another sponsored thing to look at now"))
        w(det(reel("c1", "Third normal reel about coffee roasting")))
        assertEquals(3, c.count); assertEquals(2, c.snapshot.adsSkipped)
    }

    @Test fun burnedInCaptionChurnFromSameCreatorNotRecounted() {
        val c = ReelCounter(MemStore(), { "d1" }); var t = 0L
        val base = det(reel("dana", "Original caption of this reel here"))
        c.onResult(base, t); t += 1000; c.onResult(base, t)
        assertEquals(1, c.count)
        // user scrolls away and back; now the same creator's reel presents changing overlay text every ~1s
        val other = det(reel("zed", "Different creator caption for something"))
        c.onResult(other, t + 100); t += 1200; c.onResult(other, t)
        for (i in 0 until 8) { val x = det(reel("dana", "${WORDS[i + 1]} subtitle words rolling along ${WORDS[i + 2]}")); t += 900; c.onResult(x, t) }
        assertEquals(2, c.count)
    }

    @Test fun genuineSecondReelFromSameCreatorCountsAfterSteadyThreeSeconds() {
        val c = ReelCounter(MemStore(), { "d1" }); var t = 0L
        val r1 = det(reel("dana", "First reel caption of dana here"))
        val r2 = det(reel("dana", "Totally different second reel by dana"))
        c.onResult(r1, t); t += 1000; c.onResult(r1, t); t += 200
        c.onResult(r2, t); t += 1000; c.onResult(r2, t)
        assertEquals(1, c.count)           // still waiting, looks like dana's earlier reel
        t += 2200; c.onResult(r2, t)
        assertEquals(2, c.count)
        assertTrue(c.snapshot.log.last().ambiguous)
    }

    @Test fun noCreatorKeysSharingTextAreTheSameReel() {
        assertTrue(InstagramRules.related("t:aaa|t:bbb", "t:aaa|t:ccc"))
        assertFalse(InstagramRules.related("c:x|t:aaa", "c:y|t:aaa"))
        assertFalse(InstagramRules.related("t:aaa|t:bbb", "t:ddd|t:ccc"))
    }
}

/** Tree shaped like the user's real node dump (IDs verified 2026-12-02); handle/caption text replaced. */
fun realReel(user: String, caption: String, extra: List<UiNode> = emptyList()): FakeNode {
    val author = FakeNode(viewId = "com.instagram.android:id/clips_author_info_component", centerY = 1900, children = listOf(
        FakeNode(contentDescription = "Profile picture of $user", centerY = 1890),
        FakeNode(viewId = InstagramRules.USERNAME_ID, text = user, contentDescription = user, centerY = 1890)))
    val kids: List<UiNode> = listOf(
        author,
        FakeNode(viewId = "com.instagram.android:id/inline_follow_button", text = "Follow", contentDescription = "Follow SOME DISPLAY NAME", centerY = 1890),
        FakeNode(viewId = InstagramRules.CAPTION_ID, centerY = 2000, children = listOf(FakeNode(contentDescription = "$caption …", centerY = 2000))),
        FakeNode(text = "Liked by someone and others", centerY = 2080)) + extra
    val media = FakeNode(viewId = "com.instagram.android:id/clips_media_info_component", centerY = 1950, children = kids)
    val page = FakeNode(children = listOf(media))
    return FakeNode(viewId = "android:id/content", children = listOf(FakeNode(viewId = InstagramRules.PAGER_ID, children = listOf(page))))
}

class RealStructureTest {
    private fun det(n: UiNode) = InstagramRules.detect(n, 1080, 2400)

    @Test fun creatorAndCaptionComeFromVerifiedIds() {
        val r = det(realReel("daniella_o", "Should I be worried??")) as DetectResult.Reel
        assertEquals("@daniella_o|should i be worried??", r.label)
        assertTrue(r.key.startsWith("c:") && r.key.contains("|t:"))
    }

    @Test fun followAndLikedByDoNotMarkAd() {
        assertTrue(det(realReel("daniella_o", "Should I be worried??")) is DetectResult.Reel)
    }

    @Test fun sponsoredLabelInMediaInfoIsAdWithMarker() {
        val a = det(realReel("brandx", "Our new product", listOf(FakeNode(text = "Sponsored", centerY = 1930)))) as DetectResult.Ad
        assertEquals("label:sponsored", a.why)
    }

    @Test fun sponsoredWordInsideCaptionIsNotAnAd() {
        val n = realReel("creator1", "Sponsored")
        assertTrue(det(n) is DetectResult.Reel)
    }

    @Test fun ctaInUpperHalfIsNotAnAdButLowerHalfIs() {
        assertTrue(det(realReel("c1", "Some caption text here", listOf(FakeNode(text = "Learn more", centerY = 600)))) is DetectResult.Reel)
        val a = det(realReel("c1", "Some caption text here", listOf(FakeNode(text = "Learn more", centerY = 2100)))) as DetectResult.Ad
        assertEquals("cta:learn more", a.why)
    }

    @Test fun markerCountsAreRecorded() {
        val c = ReelCounter(MemStore(), { "d1" })
        c.onResult(det(realReel("b1", "x ad one", listOf(FakeNode(text = "Sponsored", centerY = 1930)))), 0)
        c.onResult(det(realReel("b2", "x ad two", listOf(FakeNode(text = "Learn more", centerY = 2100)))), 5000)
        assertEquals(mapOf("label:sponsored" to 1, "cta:learn more" to 1), c.snapshot.adMarkers)
    }

    @Test fun realStructureTwentyReelsCountTwenty() {
        val c = ReelCounter(MemStore(), { "d1" }); var t = 0L
        for (i in 1..20) { val r = det(realReel("user_$i", "${WORDS[i]} ${WORDS[(i * 7) % 20 + 1]} story about something")); c.onResult(r, t); t += 900; c.onResult(r, t); t += 300 }
        assertEquals(20, c.count)
    }
}

class PolicyTest {
    private val set = Settings(limit = 50, warnBefore = 5, checkInEvery = 20, hardBlock = false, snoozeMin = 15, breakMin = 10)
    private fun run(set: Settings, upTo: Int, start: PolicyState = PolicyState(day = "d1"), now: Long = 0): List<Pair<Int, Action>> {
        var st = start; val out = ArrayList<Pair<Int, Action>>()
        for (c in 1..upTo) { val (a, n) = Policy.onCounted(set, st, c, now); st = n; if (a != Action.None) out.add(c to a) }
        return out
    }

    @Test fun checkInsEveryTwentyThenWarnThenLimit() {
        val acts = run(set, 50)
        assertEquals(listOf(20, 40, 45, 50), acts.map { it.first })
        assertTrue(acts[0].second is Action.CheckIn); assertEquals(Action.Warn(5), acts[2].second)
        assertEquals(Action.LimitReached(50, 50), acts[3].second)
    }

    @Test fun limitPromptRepeatsEveryTenAfterContinue() {
        val acts = run(set.copy(checkInEvery = 0), 75).filter { it.second is Action.LimitReached }
        assertEquals(listOf(50, 60, 70), acts.map { it.first })
    }

    @Test fun snoozeSuppressesCheckInsAndSoftLimit() {
        val st = Policy.snooze(set, PolicyState(day = "d1"), 0, 0)
        val acts = run(set.copy(warnBefore = 0), 60, st, now = 1000)
        assertTrue(acts.isEmpty())
        val after = run(set.copy(warnBefore = 0), 60, st, now = 16 * 60_000L)
        assertTrue(after.isNotEmpty())
    }

    @Test fun hardBlockAtLimitUntilMidnight() {
        val hs = set.copy(hardBlock = true)
        assertEquals(Action.None, Policy.gate(hs, PolicyState(), 49, 0))
        assertEquals(Action.Blocked(Action.Reason.HARD_LIMIT, null), Policy.gate(hs, PolicyState(), 50, 0))
        val acts = run(hs, 50); assertEquals(Action.Blocked(Action.Reason.HARD_LIMIT, null), acts.last().second)
        // snooze must not lift a hard block
        val sn = Policy.snooze(hs, PolicyState(), 50, 0)
        assertTrue(Policy.gate(hs, sn, 50, 1000) is Action.Blocked)
        // new day, count resets to 0 -> unblocked
        assertEquals(Action.None, Policy.gate(hs, Policy.roll(sn, "d2"), 0, 1000))
    }

    @Test fun breakBlocksThenExpires() {
        val st = Policy.startBreak(set, PolicyState(day = "d1"), 1000)
        assertEquals(1, st.breaks)
        assertTrue(Policy.gate(set, st, 3, 1000 + 5 * 60_000L) is Action.Blocked)
        assertEquals(Action.None, Policy.gate(set, st, 3, 1000 + 10 * 60_000L + 1))
    }

    @Test fun breakSurvivesDayRollButCountersReset() {
        val st = Policy.startBreak(set, PolicyState(day = "d1", lastCheckIn = 20, warned = true), 0)
        val r = Policy.roll(st, "d2")
        assertEquals(st.breakUntil, r.breakUntil); assertEquals(0, r.lastCheckIn); assertFalse(r.warned); assertEquals(0, r.breaks)
    }

    @Test fun clearBreakAndSnooze() {
        val st = Policy.endBreakAndSnooze(Policy.startBreak(set, Policy.snooze(set, PolicyState(), 0, 0), 0))
        assertEquals(0L, st.breakUntil); assertEquals(0L, st.snoozeUntil)
    }

    @Test fun offWhenAllZero() {
        assertTrue(run(Settings(), 200).isEmpty())
        assertEquals(Action.None, Policy.gate(Settings(hardBlock = true), PolicyState(), 500, 0))
    }
}

class StatsTest {
    private val days = (3..9).map { DayRec("2026-12-%02d".format(it), 10, 600_000, 1) } + (29..30).map { DayRec("2026-11-$it", 20, 0, 1) }
    private val today = CounterState(day = "2026-12-10", count = 5, feedMillis = 120_000, sessions = listOf(SessionRec(0, 0, 5, 120_000)), days = days)
    private val list = Stats.daily(today, mapOf("2026-12-08" to 2), 1)

    @Test fun dailyIncludesTodayAndBreaks() {
        assertEquals(10, list.size); assertEquals("2026-12-10", list.last().day)
        assertEquals(2, list.first { it.day == "2026-12-08" }.breaks); assertEquals(1, list.last().breaks)
    }

    @Test fun summaryWindowsAndChange() {
        val s = Stats.summary(list, "2026-12-10")
        assertEquals(65, s.last7); assertEquals(50, s.prev7); assertEquals(30, s.changePct)
        assertEquals(115, s.last30); assertEquals(3, s.breaks7)
        assertEquals(5, s.today!!.count); assertEquals(120_000L, s.avgSessionMillisToday)
        assertEquals(20, s.best!!.count)
    }

    @Test fun noEarlierDataGivesNullChange() {
        val l = Stats.daily(CounterState(day = "2026-12-10", count = 3), emptyMap(), 0)
        assertNull(Stats.summary(l, "2026-12-10").changePct)
    }

    @Test fun weeklyAndMonthly() {
        val w = Stats.weekly(list, "2026-12-10", 3)
        assertEquals(65, w[0].second); assertEquals(50, w[1].second); assertEquals(0, w[2].second)
        val m = Stats.monthly(list)
        assertEquals("2026-12" to 75, m[0]); assertEquals("2026-11" to 40, m[1])
    }

    @Test fun renderMentionsEverything() {
        val t = Stats.render(list, "2026-12-10")
        assertTrue(t.contains("Last 7 days: 65")); assertTrue(t.contains("+30%")); assertTrue(t.contains("Monthly:"))
    }
}

class LockTest {
    private val H = 3_600_000L
    @Test fun lockActiveUntilEnd() {
        val l = Lock.lock(1000, 7 * 24 * H)
        assertTrue(Lock.active(l, 1000 + 7 * 24 * H - 1)); assertFalse(Lock.active(l, 1000 + 7 * 24 * H))
    }
    @Test fun cooldownEndsLockEarlyAndIsNotRestarted() {
        var l = Lock.lock(0, 30 * 24 * H)
        l = Lock.requestUnlock(l, 5 * H); assertEquals(5 * H + 24 * H, l.unlockAt)
        val again = Lock.requestUnlock(l, 20 * H); assertEquals(l.unlockAt, again.unlockAt)
        assertTrue(Lock.active(l, 29 * H - 1)); assertFalse(Lock.active(l, 29 * H))
        assertEquals(29 * H, Lock.endsAt(l))
    }
    @Test fun cancelCooldownKeepsLock() {
        val l = Lock.cancelUnlock(Lock.requestUnlock(Lock.lock(0, 10 * 24 * H), H))
        assertEquals(0L, l.unlockAt); assertTrue(Lock.active(l, 5 * 24 * H))
    }
    @Test fun cooldownCannotLengthenLock() {
        val l = Lock.requestUnlock(Lock.lock(0, 10 * H), 5 * H)   // 24h cooldown is longer than what is left
        assertEquals(10 * H, Lock.endsAt(l)); assertFalse(Lock.active(l, 10 * H))
    }
    @Test fun requestWhenNotLockedDoesNothing() {
        assertEquals(LockState(), Lock.requestUnlock(LockState(), 100))
    }
    @Test fun scheduleWindows() {
        val s = Schedule(true, setOf(1, 2, 3, 4, 5), 9 * 60, 18 * 60)
        assertTrue(Lock.inWindow(s, 1, 9 * 60)); assertTrue(Lock.inWindow(s, 5, 17 * 60 + 59))
        assertFalse(Lock.inWindow(s, 5, 18 * 60)); assertFalse(Lock.inWindow(s, 6, 12 * 60)); assertFalse(Lock.inWindow(s, 1, 8 * 60 + 59))
        assertFalse(Lock.inWindow(s.copy(enabled = false), 1, 12 * 60)); assertFalse(Lock.inWindow(s.copy(days = emptySet()), 1, 12 * 60))
    }
    @Test fun scheduleCrossingMidnight() {
        val s = Schedule(true, setOf(5), 22 * 60, 2 * 60)   // Friday 22:00 to Saturday 02:00
        assertTrue(Lock.inWindow(s, 5, 23 * 60)); assertTrue(Lock.inWindow(s, 6, 60)); assertFalse(Lock.inWindow(s, 6, 3 * 60)); assertFalse(Lock.inWindow(s, 5, 60))
        val mon = Schedule(true, setOf(1), 22 * 60, 2 * 60)
        assertTrue(Lock.inWindow(mon, 2, 60))
        val sun = Schedule(true, setOf(7), 22 * 60, 2 * 60); assertTrue(Lock.inWindow(sun, 1, 60))
    }
    @Test fun scheduleCannotChangeWhileLocked() {
        val cur = Schedule(true, setOf(1), 540, 1080); val off = Schedule(false)
        assertEquals(cur, Lock.effectiveSchedule(off, cur, true)); assertEquals(off, Lock.effectiveSchedule(off, cur, false))
    }
    @Test fun clockSetBackOrForwardWithinBootIsIgnored() {
        val g = ClockGuard()
        val t0 = g.now(1_000_000, 500, 1)
        assertEquals(1_000_000L, t0)
        assertEquals(1_010_000L, g.now(999_999_999, 10_500, 1))   // user jumped clock forward: ignored
        assertEquals(1_020_000L, g.now(5, 20_500, 1))              // user jumped back: ignored
    }
    @Test fun afterRebootClockNeverGoesBack() {
        val g = ClockGuard(); g.now(1_000_000, 500, 1); g.now(1_000_000, 100_500, 1)   // latest time seen: 1_100_000
        assertEquals(1_100_000L, g.now(10, 50, 2))                                      // reboot, clock set back: stays at latest
        assertEquals(1_150_000L, g.now(10, 50_050, 2))                                  // and keeps advancing
    }
    @Test fun breakBlocksUntilItEndsAcrossDayRoll() {
        val set = Settings(); val t0 = 1_000_000L
        val st = Policy.startBreak(set, PolicyState(day = "2026-12-02"), t0)
        val rolled = Policy.roll(st, "2026-12-03")
        assertTrue(Policy.gate(set, rolled, 0, t0 + 1000) is Action.Blocked)
        assertTrue(Policy.gate(set, rolled, 0, t0 + set.breakMin * 60_000L - 1) is Action.Blocked)
        assertEquals(Action.None, Policy.gate(set, rolled, 0, t0 + set.breakMin * 60_000L))
    }
    @Test fun breakGateIsStatelessSoReentryIsBlockedAgain() {
        val set = Settings(); val st = Policy.startBreak(set, PolicyState(day = "d"), 5_000L)
        repeat(5) { assertTrue(Policy.gate(set, st, 3, 6_000L + it * 1000) is Action.Blocked) }
    }
    @Test fun blockScreenDoesNotFlickerOnBriefNonReelFrames() {
        val d = HideDebounce(1500)
        assertFalse(d.notReel(1000)); assertFalse(d.notReel(1400)); d.reelSeen()
        assertFalse(d.notReel(2000)); assertFalse(d.notReel(3000)); assertTrue(d.notReel(3500))
        assertFalse(d.notReel(3600))
    }
    @Test fun escalationGoesBackHomeActivityAndIsRateLimited() {
        val e = Escalation(2000)
        assertEquals(Escalation.Step.BACK, e.next(10_000)); assertEquals(Escalation.Step.NONE, e.next(11_000))
        assertEquals(Escalation.Step.HOME, e.next(12_000)); assertEquals(Escalation.Step.ACTIVITY, e.next(14_000))
        assertEquals(Escalation.Step.ACTIVITY, e.next(16_000))
        e.reset(); assertEquals(Escalation.Step.BACK, e.next(16_001))
    }
}
