package com.example.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AgentService : AccessibilityService() {
    companion object { @Volatile var inst: AgentService? = null }

    private val main = Handler(Looper.getMainLooper())
    private var stopView: TextView? = null

    override fun onServiceConnected() { inst = this }
    override fun onUnbind(intent: Intent?): Boolean { inst = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun wm() = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private fun ovParams(w: Int, grav: Int) = WindowManager.LayoutParams(
        w, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = grav }

    // ----- 다른 앱 위에 뜨는 중지 버튼 / 확인창 -----
    fun showStop() {
        main.post {
            if (stopView != null) return@post
            val tv = TextView(this@AgentService).apply {
                text = "■ 중지"; textSize = 14f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = GradientDrawable().apply { setColor(0xE6D93025.toInt()); cornerRadius = dp(22).toFloat() }
                setOnClickListener { Run.cancelled = true; text = "중지 중…" }
            }
            val lp = ovParams(WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { y = dp(160); x = dp(8) }
            try { wm().addView(tv, lp); stopView = tv } catch (e: Exception) {}
        }
    }

    fun hideStop() {
        main.post {
            stopView?.let { try { wm().removeView(it) } catch (e: Exception) {} }
            stopView = null
        }
    }

    fun setStatus(s: String) { main.post { stopView?.text = "■ 중지 · $s" } }

    /** 반환: 0 거부, 1 허용, 2 항상 허용 */
    fun confirmOverlay(title: String, msg: String, yes: String, canAlways: Boolean): Int {
        val latch = CountDownLatch(1)
        var res = 0
        main.post {
            val box = LinearLayout(this@AgentService).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(12))
                background = GradientDrawable().apply { setColor(0xFF2B2B2E.toInt()); cornerRadius = dp(20).toFloat() }
            }
            fun close(r: Int) {
                res = r
                try { wm().removeView(box) } catch (e: Exception) {}
                latch.countDown()
            }
            box.addView(TextView(this@AgentService).apply {
                text = title; textSize = 17f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            })
            box.addView(TextView(this@AgentService).apply {
                text = msg.take(400); textSize = 13f; setTextColor(0xFFBDC1C6.toInt()); setPadding(0, dp(8), 0, dp(12))
            })
            val row = LinearLayout(this@AgentService).apply { gravity = Gravity.END }
            fun btn(t: String, r: Int) = TextView(this@AgentService).apply {
                text = t; textSize = 15f; setTextColor(0xFFA8C7FA.toInt()); typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(10), dp(14), dp(10)); setOnClickListener { close(r) }
            }
            row.addView(btn("거부", 0))
            if (canAlways) row.addView(btn("항상 허용", 2))
            row.addView(btn(yes, 1))
            box.addView(row)
            try { wm().addView(box, ovParams(resources.displayMetrics.widthPixels * 9 / 10, Gravity.CENTER)) }
            catch (e: Exception) { close(0) }
        }
        if (!latch.await(120, TimeUnit.SECONDS)) return 0
        return res
    }

    // ----- 화면 읽기 / 조작 -----
    fun dump(): String {
        val sb = StringBuilder()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            val t = n.text ?: n.contentDescription
            if (t != null || n.isClickable || n.isScrollable || n.isEditable) {
                val r = Rect(); n.getBoundsInScreen(r)
                val fl = (if (n.isClickable) "[click]" else "") +
                    (if (n.isCheckable) (if (n.isChecked) "[checked]" else "[check]") else "") +
                    (if (n.isScrollable) "[scroll]" else "") + (if (n.isEditable) "[input]" else "") +
                    (if (n.isSelected) "[sel]" else "")
                val id = n.viewIdResourceName?.substringAfterLast('/')
                sb.append("${r.centerX()},${r.centerY()} $fl${if (id != null) " #$id" else ""} ${t ?: ""}\n")
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(rootInActiveWindow)
        return sb.toString().take(8000).ifBlank { "(비어 있음)" }
    }

    fun hasText(t: String): Boolean = rootInActiveWindow?.findAccessibilityNodeInfosByText(t)?.isNotEmpty() == true

    fun clickText(text: String): String {
        val root = rootInActiveWindow ?: return "화면 없음"
        val sorted = root.findAccessibilityNodeInfosByText(text).sortedBy { n ->
            if ((n.text ?: n.contentDescription)?.toString()?.trim().equals(text.trim(), true)) 0 else 1
        }
        for (n in sorted) {
            var cur: AccessibilityNodeInfo? = n
            while (cur != null && !cur.isClickable) cur = cur.parent
            if (cur != null && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return "클릭됨"
        }
        return "클릭할 요소를 찾지 못함"
    }

    fun scrollForward(): Boolean {
        fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.isScrollable) return n
            for (i in 0 until n.childCount) find(n.getChild(i))?.let { return it }
            return null
        }
        return find(rootInActiveWindow)?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) ?: false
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

    fun screenshot(): ByteArray? {
        if (Build.VERSION.SDK_INT < 30) return null
        val latch = CountDownLatch(1)
        var out: ByteArray? = null
        takeScreenshot(android.view.Display.DEFAULT_DISPLAY, Executors.newSingleThreadExecutor(),
            object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    try {
                        val hb = r.hardwareBuffer
                        val bmp = Bitmap.wrapHardwareBuffer(hb, r.colorSpace)
                        if (bmp != null) {
                            val sw = bmp.copy(Bitmap.Config.ARGB_8888, false)
                            val sc = Bitmap.createScaledBitmap(sw, sw.width / 2, sw.height / 2, true)
                            val bo = ByteArrayOutputStream()
                            sc.compress(Bitmap.CompressFormat.JPEG, 80, bo)
                            out = bo.toByteArray()
                        }
                        hb.close()
                    } catch (e: Exception) {}
                    latch.countDown()
                }
                override fun onFailure(code: Int) { latch.countDown() }
            })
        latch.await(8, TimeUnit.SECONDS)
        return out
    }
}
