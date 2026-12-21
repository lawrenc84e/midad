package com.midad.app

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

class SlowlyAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var bubble: TextView? = null
    private var capturing = false
    private var stepCount = 0
    private var stagnantSteps = 0
    private var missingRootRetries = 0
    private val captured = linkedSetOf<String>()
    private var lastPageKey = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = serviceInfo.apply {
            packageNames = null
            eventTypes = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_SCROLLED or
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            feedbackType = android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 250
            flags = flags or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        showBubble()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Browsing is passive. Capture starts only after the user taps the floating button.
    }

    override fun onInterrupt() = Unit

    private fun showBubble() {
        if (bubble != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = TextView(this).apply {
            text = "م"
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF9B6B4A.toInt())
                setStroke(dp(2), 0xFFFFFCF7.toInt())
            }
            elevation = dp(8).toFloat()
            contentDescription = "التقاط الصفحة وحفظها في مِداد"
        }
        val params = WindowManager.LayoutParams(
            dp(54), dp(54),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(10)
            y = 0
        }
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) moved = true
                    if (moved) {
                        params.x = (startX - dx).coerceAtLeast(0)
                        params.y = startY + dy
                        try { windowManager?.updateViewLayout(view, params) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) startCapture()
                    true
                }
                else -> true
            }
        }
        try {
            windowManager?.addView(view, params)
            bubble = view
        } catch (_: Exception) {
            bubble = null
        }
    }

    private fun startCapture() {
        if (capturing) return
        capturing = true
        stepCount = 0
        stagnantSteps = 0
        missingRootRetries = 0
        captured.clear()
        lastPageKey = ""
        bubble?.text = "…"
        Toast.makeText(this, "مِداد يلتقط الصفحة…", Toast.LENGTH_SHORT).show()
        // Allow the visible conversation to finish its initial layout before reading.
        handler.postDelayed({ captureCurrentPage() }, 1000)
    }

    private fun captureCurrentPage() {
        if (!capturing) return
        if (stepCount >= 60) {
            finishCapture(complete = false)
            return
        }
        val root = rootInActiveWindow
        if (root == null) {
            missingRootRetries++
            if (missingRootRetries >= 5) {
                finishCapture(complete = false)
            } else {
                handler.postDelayed({ captureCurrentPage() }, 900)
            }
            return
        }
        missingRootRetries = 0

        val before = captured.size
        collectText(root, captured, 0)
        val pageKey = captured.joinToString("|").hashCode().toString()
        if (pageKey == lastPageKey || captured.size == before) stagnantSteps++ else stagnantSteps = 0
        lastPageKey = pageKey

        val scrollNode = findLargestScrollable(root, null, 0)
        root.recycle()

        if (scrollNode == null) {
            finishCapture(complete = false)
            return
        }
        val advanced = try {
            scrollNode.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        } catch (_: Exception) {
            false
        } finally {
            scrollNode.recycle()
        }

        if (!advanced) {
            finishCapture(complete = true)
            return
        }
        stepCount++
        if (stagnantSteps >= 4) {
            finishCapture(complete = false)
        } else {
            // Give the app time to render the next screen and load lazy/network-backed messages.
            handler.postDelayed({ captureCurrentPage() }, 1600)
        }
    }

    private fun collectText(node: AccessibilityNodeInfo, output: MutableSet<String>, depth: Int) {
        if (depth > 35 || output.size > 4000) return
        if (node.isVisibleToUser) {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrBlank() && text.length >= 2) {
                output.add(text.replace(Regex("[\\t ]+"), " ").trim())
            } else {
                val description = node.contentDescription?.toString()?.trim()
                if (!description.isNullOrBlank() && description.length >= 3) {
                    output.add(description.replace(Regex("[\\t ]+"), " ").trim())
                }
            }
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            collectText(child, output, depth + 1)
            child.recycle()
        }
    }

    private fun findLargestScrollable(
        node: AccessibilityNodeInfo,
        currentBest: AccessibilityNodeInfo?,
        depth: Int
    ): AccessibilityNodeInfo? {
        if (depth > 35) return currentBest
        var best = currentBest
        if (node.isScrollable) {
            val candidate = AccessibilityNodeInfo.obtain(node)
            if (best == null || area(candidate) > area(best)) {
                best?.recycle()
                best = candidate
            } else {
                candidate.recycle()
            }
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            best = findLargestScrollable(child, best, depth + 1)
            child.recycle()
        }
        return best
    }

    private fun area(node: AccessibilityNodeInfo): Long {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return rect.width().toLong().coerceAtLeast(0) * rect.height().toLong().coerceAtLeast(0)
    }

    private fun finishCapture(complete: Boolean) {
        if (!capturing) return
        capturing = false
        handler.removeCallbacksAndMessages(null)
        val pageEntries = captured.map { it.trim() }.filter { it.isNotBlank() }
        if (pageEntries.isNotEmpty()) {
            val prefs = getSharedPreferences("midad_local", MODE_PRIVATE)
            val old = JSONArray(prefs.getString("messages", "[]") ?: "[]")
            val updated = JSONArray()
            val baseId = System.currentTimeMillis()
            pageEntries.forEachIndexed { index, text ->
                updated.put(
                    JSONObject().put("id", baseId + index)
                        .put("text", text).put("complete", complete)
                )
            }
            for (index in 0 until old.length()) {
                val item = old.optJSONObject(index) ?: continue
                updated.put(item)
            }
            prefs.edit().putString("messages", updated.toString())
                .putBoolean("messages_split_v1", true).apply()
            val message = if (complete) "حُفظت ${pageEntries.size} مقاطع منفصلة في «رسائلي»" else
                "حُفظت المقاطع المتاحة؛ تعذّر تأكيد اكتمال الصفحة"
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "لم يتمكن مِداد من قراءة نص الصفحة", Toast.LENGTH_LONG).show()
        }
        bubble?.text = "م"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { bubble?.let { windowManager?.removeView(it) } } catch (_: Exception) {}
        bubble = null
        super.onDestroy()
    }
}
