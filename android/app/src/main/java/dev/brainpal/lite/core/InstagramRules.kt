package dev.brainpal.lite.core

import java.security.MessageDigest
import java.util.ArrayDeque
import java.util.Locale

sealed class DetectResult {
    /** Not in the Reels viewer (home feed, DMs, profile, stories, explore grid). */
    object NotReel : DetectResult()
    /** Comments / share sheet open: do not count and do not move the baseline. */
    object Paused : DetectResult()
    /** A sponsored Reel (ad): shown, never counted. [key] identifies it so one ad is noted once. */
    data class Ad(val key: String, val why: String) : DetectResult()
    /** In the Reels viewer but no usable identity text yet (loading). */
    object NoKey : DetectResult()
    /** [key] is hashed ("creator|caption"); [label] is readable, for debug logs only. */
    data class Reel(val key: String, val label: String) : DetectResult()
}

/**
 * Instagram Reels rules. Isolated here so an Instagram UI change touches only this file.
 * Approach ported (not copied) from AntiDoom's ReelDetector (GPL-3.0), see NOTICE.
 */
object InstagramRules {
    const val PKG = "com.instagram.android"
    const val PAGER_ID = "$PKG:id/clips_viewer_view_pager"
    /** VERIFIED on the user's Instagram (node dump, 2026-12-02): username Button text = handle, caption component desc = caption. */
    const val USERNAME_ID = "$PKG:id/clips_author_username"
    const val CAPTION_ID = "$PKG:id/clips_caption_component"
    val PAUSE_IDS = setOf("$PKG:id/layout_comment_thread_edittext", "$PKG:id/bottom_sheet_container")

    private const val MAX_NODES = 600
    private const val PART_LEN = 40
    private const val MAX_PARTS = 4
    private const val MIN_PART = 12

    private val HANDLE = Regex("""(?<![\p{L}\p{N}_.])@[\p{L}\p{N}_.\-]{2,30}""")
    private val REEL_BY = Regex("""(?i)\breel (?:by|oleh|dari) ([\p{L}\p{N}_.]{2,30}?)\.?(?:\s|$)""")
    private val NUMBER = Regex("""\d[\d.,:]*\s*[KkMmBb]?""")
    private val LETTER = Regex("""\p{L}""")
    private val WS = Regex("""\s+""")

    private val LABELS = setOf(
        "home", "reels", "reel", "search", "create", "profile", "explore", "more", "back", "close", "pause",
        "play", "mute", "unmute", "sponsored", "like", "comment", "share", "send", "save", "follow",
        "following", "remix", "original audio", "audio", "messages", "menu", "see translation",
        "view product", "show more", "more options", "more actions",
    )
    private val ACTION_PREFIXES = listOf(
        "like", "unlike", "comment", "view comment", "share", "remix", "follow", "save", "send", "more",
        "go to", "open ", "view ", "see more", "original audio", "original sound", "reel by", "sponsored",
        "reposted", "liked by", "double tap", "suggested", "turn sound", "profile picture", "audio ",
        "add to", "visit", "mute", "unmute", "shared by", "paid partnership",
    )
    private val CONTAINS_LABELS = listOf(
        "liked this", "profile picture", "sound off", "sound on", "audio is muted", "double tap",
        "translate with ai", "see translation",
    )
    /** Whole-text matches that mark a sponsored reel. UNVERIFIED against a real dump: Instagram labels ads "Sponsored" and adds a call-to-action button. */
    private val AD_LABELS = setOf("sponsored", "ad", "promoted")
    private val AD_CTAS = setOf("learn more", "shop now", "install now", "install", "sign up", "book now", "order now", "get offer", "apply now", "download", "contact us", "get quote", "see menu", "send message", "watch more", "use app")
    private fun adReason(t: String): String? {
        val l = t.trim().lowercase(Locale.ROOT).trimEnd('.', '·', ' ')
        return when {
            l in AD_LABELS -> "label:$l"
            l.length <= 40 && l.startsWith("sponsored") -> "label:sponsored*"
            l in AD_CTAS -> "cta:$l"
            else -> null
        }
    }

    private val PROGRESS = listOf(" seconds of ", " second of ", " minutes of ", " minute of ")

    private fun visibleWithin(n: UiNode, w: Int, h: Int) =
        n.isVisible && (w <= 0 || (n.centerX in 0 until w && n.centerY in 0 until h))

    /** BFS for the first visible node with [ids]. */
    private fun findVisible(root: UiNode, ids: Set<String>): UiNode? {
        val q = ArrayDeque<UiNode>(); q.add(root); var seen = 0
        while (q.isNotEmpty() && seen < 2000) {
            val n = q.poll() ?: break; seen++
            if (n.viewId in ids && n.isVisible) return n
            q.addAll(n.children)
        }
        return null
    }

    fun detect(root: UiNode, screenW: Int, screenH: Int): DetectResult {
        val pager = findVisible(root, setOf(PAGER_ID)) ?: return DetectResult.NotReel
        if (findVisible(root, PAUSE_IDS) != null) return DetectResult.Paused
        return scan(pager, screenW, screenH)
    }

    private fun scan(scope: UiNode, w: Int, h: Int): DetectResult {
        var handle: String? = null
        var idCreator: String? = null
        var idCaption: String? = null
        var adWhy: String? = null
        val parts = ArrayList<String>(MAX_PARTS)
        val q = ArrayDeque<Pair<UiNode, Boolean>>(); q.add(scope to false); var visited = 0
        while (q.isNotEmpty() && visited < MAX_NODES) {
            val (n, parentInCaption) = q.poll() ?: break; visited++
            if (!visibleWithin(n, w, h)) continue   // neighbour pages sit off-screen
            val inCaption = parentInCaption || n.viewId == CAPTION_ID
            for (raw in listOf(n.text, n.contentDescription)) {
                val t = raw?.trim()?.replace('\n', ' ') ?: continue
                if (t.isEmpty()) continue
                // Ad markers are ignored inside the caption (a creator can write "Sponsored" or "Learn more").
                // Call-to-action labels must sit in the lower half of the screen, where Instagram puts them.
                if (adWhy == null && !inCaption) {
                    adReason(t)?.let { why -> if (!why.startsWith("cta:") || h <= 0 || n.centerY > h / 2) adWhy = why }
                }
                if (n.viewId == USERNAME_ID && idCreator == null) {
                    val u = t.trimStart('@').trim().lowercase(Locale.ROOT)
                    if (u.length >= 2) idCreator = "@$u"
                }
                if (inCaption && idCaption == null) captionKey(t)?.let { idCaption = it }
                if (handle == null) {
                    REEL_BY.find(t)?.let { handle = "@" + it.groupValues[1].trimEnd('.').lowercase(Locale.ROOT) }
                        ?: HANDLE.find(t)?.let { handle = it.value.trimEnd('.', '-').lowercase(Locale.ROOT) }
                }
                if (parts.size < MAX_PARTS && !inCaption) clean(t)?.let { if (it !in parts) parts.add(it) }
                if (parts.size < MAX_PARTS && inCaption) clean(t)?.let { if (it !in parts) parts.add(it) }
            }
            for (c in n.children) q.add(c to inCaption)
        }
        val creator = idCreator ?: handle
        if (adWhy != null) {
            val adKey = (listOfNotNull(creator?.let { "c:" + hash(it) }) + parts.take(2).map { "t:" + hash(it) }).joinToString("|").ifEmpty { "ad" }
            return DetectResult.Ad(adKey, adWhy!!)
        }
        if (idCreator != null || idCaption != null) {
            val tagged = listOfNotNull(idCreator?.let { "c" to it }, idCaption?.let { "t" to it })
            return DetectResult.Reel(tagged.joinToString("|") { it.first + ":" + hash(it.second) }, tagged.joinToString("|") { it.second })
        }
        if (handle == null && parts.isEmpty()) return DetectResult.NoKey
        val caption = parts.maxByOrNull { it.length }
        val tagged = if (handle != null) listOfNotNull("c" to handle, caption?.let { "t" to it })
            else parts.sortedByDescending { it.length }.take(2).map { "t" to it }
        return DetectResult.Reel(tagged.joinToString("|") { it.first + ":" + hash(it.second) }, tagged.joinToString("|") { it.second })
    }

    /** Caption identity from the caption component: text before "…", digits stripped, first 40 chars. */
    internal fun captionKey(text: String): String? {
        val cut = text.split('…', '\u2026').first().replace("\u2060", "").lowercase(Locale.ROOT)
        val norm = WS.replace(NUMBER.replace(cut, "#"), " ").trim()
        if (LETTER.findAll(norm).count() < 3) return null
        return norm.take(PART_LEN)
    }

    internal fun clean(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        if (PROGRESS.any { lower.contains(it) }) return null
        val norm = WS.replace(NUMBER.replace(lower, "#"), " ").trim()
        if (LETTER.findAll(norm).count() < 3) return null
        if (norm.length < MIN_PART || norm in LABELS) return null
        if (HANDLE.containsMatchIn(norm) && norm.length < 60) return null
        if (norm.length < 160 && ACTION_PREFIXES.any { norm.startsWith(it) }) return null
        if (CONTAINS_LABELS.any { norm.contains(it) }) return null
        return norm.take(PART_LEN) + if (norm.length > PART_LEN) "…" else ""
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    /** Same video at different load stages ("@x" then "@x|caption"). */
    fun sameReel(a: String, b: String): Boolean {
        if (a == b) return true
        val pa = a.split('|').toSet(); val pb = b.split('|').toSet()
        return pa.containsAll(pb) || pb.containsAll(pa)
    }
    /** Same creator hash ("c:" part) - live/burned-in captions keep rewriting the caption part. */
    /**
     * Could [a] and [b] be the same video seen at different moments? Same fingerprint or subset, same creator,
     * or (when neither has a creator) any shared text part.
     */
    fun related(a: String, b: String): Boolean {
        if (sameReel(a, b) || sharesPart(a, b)) return true
        fun noCreator(k: String) = k.split('|').none { it.startsWith("c:") }
        return noCreator(a) && noCreator(b) && a.split('|').toSet().intersect(b.split('|').toSet()).isNotEmpty()
    }

    fun sharesPart(a: String, b: String): Boolean {
        fun creators(k: String) = k.split('|').filter { it.startsWith("c:") }.toSet()
        return creators(a).intersect(creators(b)).isNotEmpty()
    }
}
