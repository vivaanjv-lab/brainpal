package dev.brainpal.lite

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Writes the accessibility tree of the foreground Instagram window so real resource IDs can be inspected. */
object Dumper {
    fun file(ctx: Context) = File(ctx.getExternalFilesDir(null), "node-dumps.txt")

    fun snapshot(ctx: Context, root: AccessibilityNodeInfo, label: String, event: String) {
        val sb = StringBuilder()
        val v = try { ctx.packageManager.getPackageInfo("com.instagram.android", 0).versionName } catch (_: Exception) { "?" }
        sb.append("=== ").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()))
            .append(" label=").append(label).append(" event=").append(event)
            .append(" instagram=").append(v).append(" android=").append(Build.VERSION.RELEASE).append("/sdk").append(Build.VERSION.SDK_INT)
            .append(" device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        walk(root, 0, sb, intArrayOf(0))
        val f = file(ctx)
        // keep file bounded: drop oldest content past ~600KB
        val old = if (f.exists()) f.readText() else ""
        val merged = (old + sb).let { if (it.length > 600_000) it.substring(it.length - 600_000).substringAfter("\n=== ", "").let { s -> "=== $s" } else it }
        f.writeText(merged)
    }

    private fun walk(n: AccessibilityNodeInfo, depth: Int, sb: StringBuilder, count: IntArray) {
        if (count[0]++ > 1500 || depth > 40) return
        val b = android.graphics.Rect(); n.getBoundsInScreen(b)
        sb.append("  ".repeat(depth)).append(n.className).append(" id=").append(n.viewIdResourceName)
            .append(" vis=").append(n.isVisibleToUser).append(" b=").append(b.flattenToString())
            .append(" clk=").append(n.isClickable).append(" sel=").append(n.isSelected)
        n.text?.let { sb.append(" text=\"").append(it.toString().replace("\n", "\\n").take(200)).append('"') }
        n.contentDescription?.let { sb.append(" desc=\"").append(it.toString().replace("\n", "\\n").take(200)).append('"') }
        sb.append('\n')
        for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, depth + 1, sb, count) }
    }
}
