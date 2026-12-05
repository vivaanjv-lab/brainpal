package dev.brainpal.lite

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import dev.brainpal.lite.core.UiNode

/** Lazy adapter. Children are fetched on demand; recycled never needed on API 33+, harmless before. */
class AndroidNode(private val n: AccessibilityNodeInfo) : UiNode {
    private val r = Rect().also { n.getBoundsInScreen(it) }
    override val viewId: String? get() = n.viewIdResourceName
    override val text: String? get() = n.text?.toString()
    override val contentDescription: String? get() = n.contentDescription?.toString()
    override val isVisible: Boolean get() = n.isVisibleToUser
    override val centerX: Int get() = r.centerX()
    override val centerY: Int get() = r.centerY()
    override val children: List<UiNode>
        get() = (0 until n.childCount).mapNotNull { i -> try { n.getChild(i)?.let(::AndroidNode) } catch (_: Exception) { null } }
    val raw: AccessibilityNodeInfo get() = n
    val bounds: Rect get() = r
}
