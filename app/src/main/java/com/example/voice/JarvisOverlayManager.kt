package com.example.voice

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.MainActivity
import kotlin.math.abs

private const val TAG = "JarvisOverlay"

enum class OverlayCardMode {
    HIDDEN,
    BUBBLE,
    EXPANDED
}

/**
 * Gemini-style floating overlay manager:
 * - Invisible during idle standby by default (so Reels/Shorts play unobstructed),
 *   or optional mini orb bubble if enabled in Systems.
 * - Slides up a sleek dark-glass Gemini-inspired bottom sheet with an animated
 *   Cyan-Blue-Violet aura glow bar when "Hey JARVIS" activates, then dismisses cleanly.
 */
class JarvisOverlayManager(
    private val context: Context,
    private val onMicRequested: () -> Unit,
    private val onStopRequested: () -> Unit,
    private val onCollapseRequested: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var currentMode = OverlayCardMode.HIDDEN
    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var pulseAnimator: ValueAnimator? = null

    private var cardView: View? = null
    private var cardStatusText: TextView? = null
    private var cardQueryText: TextView? = null
    private var cardReplyText: TextView? = null
    private var cardSparkleView: TextView? = null
    private var cardGlowBar: View? = null
    private var glowBarAnimator: ValueAnimator? = null
    private var cardBorderDrawable: GradientDrawable? = null

    private var savedBubbleX = dp(16)
    private var savedBubbleY = dp(240)

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun canDrawOverlays(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true

    fun showBubble() = runOnMain {
        if (!canDrawOverlays()) return@runOnMain
        if (currentMode == OverlayCardMode.BUBBLE && bubbleView != null) return@runOnMain
        hideCardOnly()

        val orbSize = dp(54)
        val container = FrameLayout(context).apply {
            val outerGlow = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#CC00E5FF"),
                    Color.parseColor("#AA2979FF"),
                    Color.parseColor("#CC7C4DFF"),
                    Color.parseColor("#BBFF4DCA")
                )
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.parseColor("#D0A6F7FF"))
            }
            background = outerGlow
            elevation = dp(12).toFloat()

            val innerCore = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#AA070C1A"))
                    setStroke(dp(1), Color.parseColor("#8800E5FF"))
                }
            }
            addView(innerCore, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER))

            val label = TextView(context).apply {
                text = "✦"
                setTextColor(Color.parseColor("#9CF4FF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                gravity = Gravity.CENTER
            }
            addView(label, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        val params = WindowManager.LayoutParams(
            orbSize,
            orbSize,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = savedBubbleX
            y = savedBubbleY
        }

        attachBubbleTouchListener(container, params)

        runCatching {
            windowManager.addView(container, params)
            bubbleView = container
            bubbleParams = params
            currentMode = OverlayCardMode.BUBBLE
            startBubblePulse(container)
        }.onFailure {
            Log.e(TAG, "Failed to attach floating bubble", it)
        }
    }

    fun showExpandedCard(
        status: String,
        query: String = "",
        reply: String = "",
        accentHex: String = "#4FC3F7"
    ) = runOnMain {
        if (!canDrawOverlays()) return@runOnMain

        if (currentMode != OverlayCardMode.EXPANDED || cardView == null) {
            hideBubbleOnly()
            buildAndAttachCard()
        }
        updateCardContent(status = status, query = query, reply = reply, accentHex = accentHex)
    }

    fun updateCardIfExpanded(
        status: String,
        query: String? = null,
        reply: String? = null,
        accentHex: String = "#4FC3F7"
    ) = runOnMain {
        if (currentMode != OverlayCardMode.EXPANDED || cardView == null) return@runOnMain
        updateCardContent(status = status, query = query, reply = reply, accentHex = accentHex)
    }

    fun hideAll() = runOnMain {
        hideBubbleOnly()
        hideCardOnly()
        currentMode = OverlayCardMode.HIDDEN
    }

    fun isExpanded(): Boolean = currentMode == OverlayCardMode.EXPANDED

    private fun buildAndAttachCard() {
        val borderDrawable = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#FA131726"), Color.parseColor("#FC0C101C"))
        ).apply {
            cornerRadius = dp(28).toFloat()
            setStroke(dp(1), Color.parseColor("#557AA8FF"))
        }
        cardBorderDrawable = borderDrawable

        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = borderDrawable
            elevation = dp(20).toFloat()
            clipToOutline = true
        }

        // Gemini-style top aura light bar
        val glowBar = View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.parseColor("#00E5FF"),
                    Color.parseColor("#448AFF"),
                    Color.parseColor("#9C6BFF"),
                    Color.parseColor("#00E5FF")
                )
            )
        }
        cardGlowBar = glowBar
        wrapper.addView(glowBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4)))

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        wrapper.addView(root)

        // Header row: ✦ JARVIS • Status    [App] [×]
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val sparkle = TextView(context).apply {
            text = "✦"
            setTextColor(Color.parseColor("#5CE1FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(0, 0, dp(8), 0)
        }
        cardSparkleView = sparkle
        header.addView(sparkle)

        val title = TextView(context).apply {
            text = "JARVIS"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        header.addView(title)

        val statusTv = TextView(context).apply {
            text = "  •  Listening..."
            setTextColor(Color.parseColor("#8AB4F8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        cardStatusText = statusTv
        header.addView(statusTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val openBtn = makePillButton("Open", "#1E263D", "#A8C7FA") {
            runCatching {
                val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                    ?: android.content.Intent(context, MainActivity::class.java)
                launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                context.startActivity(launch)
            }
            onCollapseRequested()
        }
        header.addView(openBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(6)
        })

        val closeBtn = makePillButton("×", "#241E30", "#F28B82") {
            onCollapseRequested()
        }
        header.addView(closeBtn)
        root.addView(header)

        // Spoken Query preview
        val queryTv = TextView(context).apply {
            setTextColor(Color.parseColor("#C2D7F7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(10), 0, dp(2))
            visibility = View.GONE
        }
        cardQueryText = queryTv
        root.addView(queryTv)

        // Scrollable Reply text
        val maxReplyPx = dp(180)
        val scroll = object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val maxSpec = View.MeasureSpec.makeMeasureSpec(maxReplyPx, View.MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, maxSpec)
            }
        }.apply {
            isVerticalScrollBarEnabled = true
        }
        val replyTv = TextView(context).apply {
            setTextColor(Color.parseColor("#F1F4F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(6), 0, dp(6))
        }
        cardReplyText = replyTv
        scroll.addView(replyTv)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        // Gemini-style bottom action pills
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8), 0, 0)
        }

        val stopBtn = makePillButton("Stop", "#2A1F28", "#F28B82") {
            onStopRequested()
        }
        actions.addView(stopBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })

        val micBtn = makePillButton("✦ Speak", "#A8C7FA", "#091021") {
            onMicRequested()
        }
        actions.addView(micBtn)
        root.addView(actions)

        val screenWidth = context.resources.displayMetrics.widthPixels
        val cardWidth = minOf(screenWidth - dp(20), dp(460))
        val params = WindowManager.LayoutParams(
            cardWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(16)
        }

        runCatching {
            windowManager.addView(wrapper, params)
            cardView = wrapper
            currentMode = OverlayCardMode.EXPANDED
            startGlowBarPulse(glowBar)
        }.onFailure {
            Log.e(TAG, "Failed to attach Gemini-style overlay card", it)
        }
    }

    private fun updateCardContent(
        status: String,
        query: String?,
        reply: String?,
        accentHex: String
    ) {
        val color = runCatching { Color.parseColor(accentHex) }.getOrDefault(Color.parseColor("#8AB4F8"))
        val strokeColor = Color.argb(120, Color.red(color), Color.green(color), Color.blue(color))
        cardBorderDrawable?.setStroke(dp(1), strokeColor)
        cardStatusText?.text = "  •  $status"
        cardStatusText?.setTextColor(color)
        cardSparkleView?.setTextColor(color)

        if (query != null) {
            if (query.isBlank()) {
                cardQueryText?.visibility = View.GONE
            } else {
                cardQueryText?.visibility = View.VISIBLE
                cardQueryText?.text = "\"$query\""
            }
        }
        if (reply != null) {
            cardReplyText?.text = reply.take(1500)
            cardReplyText?.visibility = if (reply.isBlank()) View.GONE else View.VISIBLE
        }
    }

    private fun makePillButton(label: String, bgHex: String, fgHex: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(Color.parseColor(fgHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            setOnClickListener { onClick() }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBubbleTouchListener(view: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (initialTouchX - event.rawX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    savedBubbleX = params.x
                    savedBubbleY = params.y
                    runCatching { windowManager.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onMicRequested()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun startBubblePulse(target: View) {
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(0.95f, 1.07f).apply {
            duration = 1400L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val scale = anim.animatedValue as Float
                target.scaleX = scale
                target.scaleY = scale
            }
            start()
        }
    }

    private fun startGlowBarPulse(target: View) {
        glowBarAnimator?.cancel()
        glowBarAnimator = ValueAnimator.ofFloat(0.55f, 1.0f).apply {
            duration = 950L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                target.alpha = anim.animatedValue as Float
            }
            start()
        }
    }

    private fun hideBubbleOnly() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        bubbleView?.let { v ->
            runCatching { windowManager.removeViewImmediate(v) }
        }
        bubbleView = null
        bubbleParams = null
    }

    private fun hideCardOnly() {
        glowBarAnimator?.cancel()
        glowBarAnimator = null
        cardView?.let { v ->
            runCatching { windowManager.removeViewImmediate(v) }
        }
        cardView = null
        cardStatusText = null
        cardQueryText = null
        cardReplyText = null
        cardSparkleView = null
        cardGlowBar = null
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
