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
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val packageName = event?.packageName?.toString() ?: return
        if (packageName == "com.slowlyapp") {
            showBubble()
        } else {
            if (capturing) {
                capturing = false
                handler.removeCallbacksAndMessages(null)
                captured.clear()
            }
            hideBubble()
        }
        // Browsing is passive. Capture starts only after the user taps the floating button.
    }

    private fun hideBubble() {
        val view = bubble ?: return
        try { windowManager?.removeView(view) } catch (_: Exception) {}
        bubble = null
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
        val username = getSharedPreferences("midad_local", MODE_PRIVATE)
            .getString("slowly_username", "")?.trim().orEmpty()
        val activePackage = rootInActiveWindow?.packageName?.toString()
        if (activePackage != "com.slowlyapp") {
            Toast.makeText(this, "الالتقاط متاح داخل Slowly فقط", Toast.LENGTH_SHORT).show()
            return
        }
        if (username.isBlank()) {
            Toast.makeText(this, "أدخل اسم حسابك في Slowly من الإعدادات أولاً", Toast.LENGTH_LONG).show()
            return
        }
        capturing = true
        stepCount = 0
        stagnantSteps = 0
        captured.clear()
        lastPageKey = ""
        bubble?.text = "…"
        Toast.makeText(this, "مِداد يلتقط الصفحة…", Toast.LENGTH_SHORT).show()
        handler.post { captureCurrentPage() }
    }

    private fun captureCurrentPage() {
        if (!capturing) return
        if (stepCount >= 60) {
            finishCapture(complete = false)
            return
        }
        val root = rootInActiveWindow
        if (root == null) {
            finishCapture(complete = false)
            return
        }

        val before = captured.size
        val username = getSharedPreferences("midad_local", MODE_PRIVATE)
            .getString("slowly_username", "")?.trim().orEmpty()
        if (root.packageName?.toString() != "com.slowlyapp" || username.isBlank()) {
            root.recycle()
            finishCapture(complete = false)
            return
        }
        collectOutgoingLetters(root, username, captured, 0)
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
        if (stagnantSteps >= 2) {
            finishCapture(complete = false)
        } else {
            handler.postDelayed({ captureCurrentPage() }, 420)
        }
    }

    private fun collectOutgoingLetters(node: AccessibilityNodeInfo, username: String, output: MutableSet<String>, depth: Int) {
        if (depth > 35 || output.size > 100) return
        val label = node.text?.toString()?.trim()
        if (label.equals(username, ignoreCase = true)) {
            var ancestor = node.parent
            var levels = 0
            while (ancestor != null && levels < 9) {
                val block = linkedSetOf<String>()
                collectText(ancestor, block, 0)
                val normalized = block.filterNot { it.equals(username, ignoreCase = true) }
                    .joinToString("\n\n").replace(Regex("[\\t ]+"), " ").trim()
                if (normalized.length >= 40) {
                    output.add(normalized)
                    ancestor.recycle()
                    ancestor = null
                    break
                }
                val parent = ancestor.parent
                ancestor.recycle()
                ancestor = parent
                levels++
            }
            ancestor?.recycle()
        }
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            collectOutgoingLetters(child, username, output, depth + 1)
            child.recycle()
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
        val pageText = captured.joinToString("\n\n").trim()
        if (pageText.isNotBlank() && captured.isNotEmpty()) {
            val prefs = getSharedPreferences("midad_local", MODE_PRIVATE)
            val old = JSONArray(prefs.getString("style", "[]") ?: "[]")
            val updated = JSONArray().put(
                JSONObject().put("id", System.currentTimeMillis())
                    .put("text", pageText).put("complete", complete)
            )
            for (index in 0 until old.length()) {
                val item = old.optJSONObject(index) ?: continue
                updated.put(item)
            }
            prefs.edit().putString("style", updated.toString()).apply()
            val message = if (complete) "حُفظت الصفحة في «أسلوبي»" else
                "حُفظ النص المتاح؛ تعذّر تأكيد اكتمال الصفحة"
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "لم يُعثر على خطاب يحمل اسم حسابك؛ لم يُحفظ أي نص", Toast.LENGTH_LONG).show()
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
