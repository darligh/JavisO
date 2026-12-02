package com.example.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AgentService : AccessibilityService() {
    companion object { @Volatile var inst: AgentService? = null }

    override fun onServiceConnected() { inst = this }
    override fun onUnbind(intent: Intent?): Boolean { inst = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun dump(): String {
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            val t = n.text ?: n.contentDescription
            if (t != null || n.isClickable) {
                val r = Rect(); n.getBoundsInScreen(r)
                sb.append("${r.centerX()},${r.centerY()} ${if (n.isClickable) "[click] " else ""}${t ?: ""}\n")
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(rootInActiveWindow)
        return sb.toString().take(6000).ifBlank { "(비어 있음)" }
    }

    fun clickText(text: String): String {
        val nodes = rootInActiveWindow?.findAccessibilityNodeInfosByText(text) ?: return "화면 없음"
        for (n in nodes) {
            var cur: AccessibilityNodeInfo? = n
            while (cur != null && !cur.isClickable) cur = cur.parent
            if (cur != null && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return "클릭됨"
        }
        return "클릭할 요소를 찾지 못함"
    }

    fun tap(x: Float, y: Float, to: Pair<Float, Float>?): String {
        val p = Path().apply {
            moveTo(x, y)
            if (to != null) lineTo(to.first, to.second)
        }
        val dur = if (to != null) 300L else 50L
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build()
        return if (dispatchGesture(g, null, null)) "완료" else "실패"
    }

    fun typeText(text: String): String {
        val n = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return "포커스된 입력창 없음"
        val b = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return if (n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) "입력됨" else "입력 실패"
    }

    fun press(key: String): String {
        val a = when (key) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return "지원하지 않는 키"
        }
        return if (performGlobalAction(a)) "완료" else "실패"
    }
}
