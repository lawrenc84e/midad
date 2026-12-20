package com.midad.app

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

class SlowlyAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = serviceInfo.apply {
            packageNames = arrayOf("com.slowlyapp")
            eventTypes = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_SCROLLED or
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            feedbackType = android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_GENERIC
            notificationTimeout = 700
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.packageName?.toString() != "com.slowlyapp") return
        val root = rootInActiveWindow ?: return
        val found = linkedSetOf<String>()
        collectVisibleText(root, found, 0)
        if (found.isEmpty()) return

        val prefs = getSharedPreferences("midad_local", MODE_PRIVATE)
        val array = JSONArray(prefs.getString("inbox", "[]") ?: "[]")
        val known = HashSet<String>()
        for (i in 0 until array.length()) {
            val old = array.optJSONObject(i)?.optString("text").orEmpty()
            if (old.isNotBlank()) known.add(old)
        }

        var changed = false
        var sequence = 0L
        for (text in found) {
            val normalized = text.trim().replace(Regex("\\s+"), " ")
            if (normalized.length >= 40 && known.add(normalized)) {
                array.put(JSONObject()
                    .put("id", System.currentTimeMillis() + sequence++)
                    .put("text", normalized))
                changed = true
            }
        }
        if (changed) prefs.edit().putString("inbox", array.toString()).apply()
    }

    private fun collectVisibleText(node: AccessibilityNodeInfo, output: MutableSet<String>, depth: Int) {
        if (depth > 18 || output.size >= 100) return
        val value = node.text?.toString()?.trim()
        if (!value.isNullOrBlank() && value.length >= 40) output.add(value)
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            collectVisibleText(child, output, depth + 1)
        }
    }

    override fun onInterrupt() = Unit
}
