package com.jarvis.assistant.automation.accessibility

import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo

/** One semantic scroll, no coordinates, retries, text extraction or cross-window fallback. */
internal object BoundedSemanticScroll {
    enum class Dispatch { SENT, UNSUPPORTED, PROTECTED, CHANGED }

    fun dispatch(
        root: AccessibilityNodeInfo,
        direction: String,
        stillForeground: () -> Boolean,
    ): Dispatch {
        val actionId = when (direction) {
            "down" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            "up" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> return Dispatch.UNSUPPORTED
        }
        val pkg = root.packageName?.toString().orEmpty()
        val windowId = root.windowId
        if (pkg.isBlank() || windowId < 0 || !stillForeground()) return Dispatch.CHANGED
        if (FinancialScreenPolicy.isProtected(pkg)) return Dispatch.PROTECTED
        var candidate: AccessibilityNodeInfo? = null
        var ambiguous = false
        var sensitive = false
        try {
            val result = traverseBoundedTree(
                root, maxNodes = 150, maxDepth = 30, maxMillis = 100,
                childCount = { it.childCount }, child = { node, index -> node.getChild(index) },
                release = ::recycle,
            ) { node ->
                if (!node.isVisibleToUser) return@traverseBoundedTree
                if (node.isPassword || (Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive)) {
                    sensitive = true
                    return@traverseBoundedTree
                }
                if (node.isEditable || node.packageName?.toString() != pkg || node.windowId != windowId ||
                    !node.isEnabled || !node.isScrollable || node.actionList.none { it.id == actionId }
                ) return@traverseBoundedTree
                if (candidate == null) {
                    candidate = if (Build.VERSION.SDK_INT >= 33) AccessibilityNodeInfo(node) else {
                        @Suppress("DEPRECATION")
                        AccessibilityNodeInfo.obtain(node)
                    }
                } else {
                    ambiguous = true
                }
            }
            if (sensitive) return Dispatch.PROTECTED
            if (result.failed || result.truncated || !stillForeground()) return Dispatch.CHANGED
            if (ambiguous) return Dispatch.UNSUPPORTED
            val target = candidate ?: return Dispatch.UNSUPPORTED
            if (!target.refresh() || !target.isVisibleToUser || !target.isEnabled || !stillForeground()) {
                return Dispatch.CHANGED
            }
            return if (target.performAction(actionId)) Dispatch.SENT else Dispatch.UNSUPPORTED
        } finally {
            candidate?.let(::recycle)
        }
    }

    fun recycle(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < 33) {
            @Suppress("DEPRECATION")
            node.recycle()
        }
    }
}
