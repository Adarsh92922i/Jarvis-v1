package com.example.device

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "JarvisAccessibility"

class JarvisAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        Log.d(TAG, "JARVIS Accessibility Service connected.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event?.packageName?.toString()?.let { pkg ->
            if (pkg != packageName) {
                _activePackage.value = pkg
            }
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "JARVIS Accessibility Service interrupted.")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
    }

    fun swipeNextVideo(): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        // Start safely above bottom HUD cards and swipe cleanly upward to advance Reels/Shorts/feeds
        val startY = metrics.heightPixels * 0.66f
        val endY = metrics.heightPixels * 0.20f
        val gestureOk = performSwipe(x, startY, x, endY, durationMs = 300L)
        if (!gestureOk) {
            return performScrollableFallback(forward = true)
        }
        return true
    }

    fun swipePreviousVideo(): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val startY = metrics.heightPixels * 0.26f
        val endY = metrics.heightPixels * 0.74f
        val gestureOk = performSwipe(x, startY, x, endY, durationMs = 320L)
        if (!gestureOk) {
            return performScrollableFallback(forward = false)
        }
        return true
    }

    fun tapCenter(): Boolean {
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val y = metrics.heightPixels * 0.44f
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        return dispatchOnMain(GestureDescription.Builder().addStroke(stroke).build())
    }

    fun likeVisiblePost(): Boolean {
        val root = rootInActiveWindow ?: return false
        val likeNode = findClickableNodeByDescription(
            root,
            listOf("like", "heart", "पसंद", "thumbs up")
        )
        return if (likeNode != null) {
            likeNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            false
        }
    }

    fun clickCameraShutter(): Boolean {
        val root = rootInActiveWindow ?: return false
        val shutterNode = findClickableNodeByDescription(
            root,
            listOf("shutter", "take photo", "take picture", "capture", "photo", "click")
        )
        return if (shutterNode != null) {
            shutterNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            false
        }
    }

    fun isCameraAppInForeground(): Boolean {
        val pkg = _activePackage.value.lowercase()
        return "camera" in pkg || "cam" in pkg
    }

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    private fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchOnMain(GestureDescription.Builder().addStroke(stroke).build())
    }

    private fun dispatchOnMain(gesture: GestureDescription): Boolean {
        return if (Looper.myLooper() == Looper.getMainLooper()) {
            dispatchGesture(gesture, null, null)
        } else {
            mainHandler.post { dispatchGesture(gesture, null, null) }
            true
        }
    }

    private fun performScrollableFallback(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findScrollableNode(root) ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return scrollable.performAction(action)
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = findScrollableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun findClickableNodeByDescription(
        node: AccessibilityNodeInfo?,
        keywords: List<String>
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        val text = node.text?.toString()?.lowercase().orEmpty()
        if (node.isClickable && keywords.any { kw -> kw in desc || kw in text }) {
            return node
        }
        for (i in 0 until node.childCount) {
            val found = findClickableNodeByDescription(node.getChild(i), keywords)
            if (found != null) return found
        }
        return null
    }

    companion object {
        @Volatile
        var instance: JarvisAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _activePackage = MutableStateFlow("")
        val activePackage: StateFlow<String> = _activePackage.asStateFlow()
    }
}
