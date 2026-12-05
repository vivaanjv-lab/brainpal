package dev.brainpal.lite

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.Animation
import android.view.animation.ScaleAnimation
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Full-screen overlay drawn by the accessibility service (TYPE_ACCESSIBILITY_OVERLAY: no extra permission). */
class Overlay(private val svc: AccessibilityService) {
    enum class Kind { CHECK_IN, LIMIT, BLOCKED }

    private val wm = svc.getSystemService(AccessibilityService.WINDOW_SERVICE) as WindowManager
    private val h = Handler(Looper.getMainLooper())
    private var view: View? = null
    var kind: Kind? = null; private set
    val showing: Boolean get() = view != null

    private fun root(): LinearLayout = LinearLayout(svc).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        setBackgroundColor(Color.parseColor("#FF101820")); setPadding(64, 64, 64, 64)
        isClickable = true // swallow touches so the feed underneath cannot be scrolled
    }
    private fun text(t: String, size: Float, bold: Boolean = false) = TextView(svc).apply {
        text = t; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, 16, 0, 16)
    }
    private fun button(t: String, enabled: Boolean = true, onClick: () -> Unit) = Button(svc).apply {
        text = t; isEnabled = enabled; setOnClickListener { onClick() }
    }

    private fun add(v: View, k: Kind) {
        hide()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT)
        wm.addView(v, lp); view = v; kind = k
    }

    fun hide() {
        h.removeCallbacksAndMessages(null)
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null; kind = null
    }

    private fun breathing(into: LinearLayout) {
        val circle = View(svc).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#6FCF97")) }
            layoutParams = LinearLayout.LayoutParams(360, 360).apply { topMargin = 32; bottomMargin = 32 }
            startAnimation(ScaleAnimation(0.5f, 1f, 0.5f, 1f, Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f).apply {
                duration = 4000; repeatMode = Animation.REVERSE; repeatCount = Animation.INFINITE })
        }
        val label = text("Breathe in", 20f)
        into.addView(circle); into.addView(label)
        var inhale = true
        val tick = object : Runnable { override fun run() { inhale = !inhale; label.text = if (inhale) "Breathe in" else "Breathe out"; h.postDelayed(this, 4000) } }
        h.postDelayed(tick, 4000)
    }

    private fun countdown(btns: List<Button>, seconds: Int, label: TextView) {
        var left = seconds
        fun update() { label.text = if (left > 0) "You can continue in $left s" else "" ; btns.forEach { it.isEnabled = left <= 0 } }
        update()
        if (seconds <= 0) return
        val r = object : Runnable { override fun run() { left--; update(); if (left > 0) h.postDelayed(this, 1000) } }
        h.postDelayed(r, 1000)
    }

    fun showCheckIn(count: Int, limit: Int?, set: dev.brainpal.lite.core.Settings, onStop: () -> Unit, onContinue: () -> Unit, onSnooze: () -> Unit, onBreak: () -> Unit, canSnooze: Boolean = true) {
        val l = root()
        l.addView(text(if (limit != null) "Daily limit reached" else "Check in", 28f, true))
        l.addView(text(if (limit != null) "You have watched $count Reels today (limit $limit)." else "You have watched $count Reels today.", 18f))
        breathing(l)
        val cd = text("", 16f); l.addView(cd)
        val cont = button("Continue") { hide(); onContinue() }
        val snooze = button("Snooze ${set.snoozeMin} min") { hide(); onSnooze() }
        l.addView(button("Stop scrolling") { hide(); onStop() })
        l.addView(button("Take a ${set.breakMin} min break") { hide(); onBreak() })
        l.addView(cont); if (canSnooze) l.addView(snooze)
        countdown(if (canSnooze) listOf(cont, snooze) else listOf(cont), set.countdownSec, cd)
        add(l, if (limit != null) Kind.LIMIT else Kind.CHECK_IN)
    }

    fun showBlocked(reason: String, onBack: () -> Unit, onHome: () -> Unit) {
        if (kind == Kind.BLOCKED) return
        val l = root()
        l.addView(text("Reels are blocked", 28f, true))
        l.addView(text(reason, 18f))
        l.addView(text("The rest of Instagram (messages, profile, home) still works.", 14f))
        l.addView(button("Back") { onBack() })
        l.addView(button("Go to home screen") { onHome() })
        add(l, Kind.BLOCKED)
    }
}
