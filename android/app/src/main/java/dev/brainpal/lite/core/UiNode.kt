package dev.brainpal.lite.core

/** Minimal view of an accessibility node so detection can be unit-tested on the JVM. */
interface UiNode {
    val viewId: String?
    val text: String?
    val contentDescription: String?
    val isVisible: Boolean
    val centerX: Int
    val centerY: Int
    val children: List<UiNode>
}
