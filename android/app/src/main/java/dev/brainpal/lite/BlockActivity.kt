package dev.brainpal.lite

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Full-screen fallback block screen, used only if Back and Home did not leave the Reels viewer. */
class BlockActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.parseColor("#FF101820")); setPadding(64, 64, 64, 64) }
        l.addView(TextView(this).apply { text = "Reels are blocked"; textSize = 28f; setTextColor(Color.WHITE); gravity = Gravity.CENTER })
        l.addView(TextView(this).apply { text = intent.getStringExtra("msg") ?: ""; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, 24, 0, 24) })
        l.addView(Button(this).apply { text = "Go to home screen"; setOnClickListener { home() } })
        setContentView(l)
    }
    private fun home() { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
    @Deprecated("") override fun onBackPressed() { home() }
}
