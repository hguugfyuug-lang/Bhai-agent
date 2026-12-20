package com.example.service

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

private const val TAG = "SkydiveOverlay"

/**
 * Floating Skydive Orb Bubble + Expandable Mini Status Pill + Animated Target Cursor.
 * Uses WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY so NO extra overlay permission
 * is required once BHAI AGENT Pilot Accessibility Service is turned on!
 */
class SkydiveFloatingController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onOrbTap: () -> Unit,
    private val onStopTap: () -> Unit,
    private val onApproveTap: () -> Unit,
    private val onSkipTap: () -> Unit,
    private val onOrbDismissed: () -> Unit = {},
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    private var orbView: View? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var orbBg: GradientDrawable? = null
    private var orbGlyph: TextView? = null

    private var pillView: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillTitle: TextView? = null
    private var pillSub: TextView? = null
    private var pillProgressTrack: View? = null
    private var pillProgressFill: View? = null
    private var pillChecklistBox: LinearLayout? = null
    private var pillExpandBtn: TextView? = null
    private var pillActionsRow: LinearLayout? = null
    private var approveBtn: TextView? = null
    private var skipBtn: TextView? = null
    private var stopBtn: TextView? = null
    private var checklistExpanded = false

    private var cursorView: FrameLayout? = null
    private var cursorLabel: TextView? = null
    private var cursorParams: WindowManager.LayoutParams? = null
    private var lastCursorX: Float = -1f
    private var lastCursorY: Float = -1f

    private var guideViews: MutableList<View> = mutableListOf()

    private var dismissView: FrameLayout? = null
    private var dismissBg: GradientDrawable? = null

    private val colorObsidian = Color.parseColor("#F206070B")
    private val colorCyan = Color.parseColor("#18F2B2")     // v2 Aurora Mint primary
    private val colorEmerald = Color.parseColor("#18F2B2")  // v2 Aurora Mint listening
    private val colorSky = Color.parseColor("#9D7BFF")      // v2 Quantum Violet running
    private val colorCoral = Color.parseColor("#FF5C7C")    // v2 Crimson Flare safety
    private val colorText = Color.parseColor("#F5F7FB")
    private val colorMuted = Color.parseColor("#9AA3B8")

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics,
    ).toInt()

    fun showOrb() {
        mainHandler.post {
            if (orbView != null) return@post
            try {
                val size = dp(56)
                val container = FrameLayout(context)

                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colorObsidian)
                    setStroke(dp(2), colorCyan)
                }
                orbBg = bg
                container.background = bg
                container.elevation = dp(8).toFloat()

                val glyph = TextView(context).apply {
                    text = "◉"
                    textSize = 22f
                    setTextColor(colorCyan)
                    gravity = Gravity.CENTER
                    typeface = Typeface.DEFAULT_BOLD
                }
                orbGlyph = glyph
                container.addView(
                    glyph,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )

                val dm = context.resources.displayMetrics
                val params = WindowManager.LayoutParams(
                    size,
                    size,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = dm.widthPixels - size - dp(12)
                    y = (dm.heightPixels * 0.44f).toInt()
                }

                attachDragAndTapListener(container, params)
                windowManager.addView(container, params)
                orbView = container
                orbParams = params
                Log.d(TAG, "Floating Skydive orb attached")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to show floating orb", e)
            }
        }
    }

    fun setOrbVisible(visible: Boolean) {
        mainHandler.post {
            if (visible) {
                if (orbView == null) {
                    showOrb()
                } else {
                    orbView?.visibility = View.VISIBLE
                }
            } else {
                orbView?.visibility = View.GONE
            }
        }
    }

    private fun attachDragAndTapListener(view: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var moved = false
        var overDismiss = false
        val slop = dp(10)

        view.setOnTouchListener { _, event ->
            val dm = context.resources.displayMetrics
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    moved = false
                    overDismiss = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).toInt()
                    val dy = (event.rawY - touchStartY).toInt()
                    if (abs(dx) > slop || abs(dy) > slop) {
                        if (!moved) {
                            showDismissTarget()
                        }
                        moved = true
                    }
                    if (moved) {
                        params.x = (initialX + dx).coerceIn(0, (dm.widthPixels - view.width).coerceAtLeast(0))
                        params.y = (initialY + dy).coerceIn(dp(24), (dm.heightPixels - view.height).coerceAtLeast(0))
                        try {
                            windowManager.updateViewLayout(view, params)
                        } catch (_: Exception) {
                        }
                        val centerX = params.x + view.width / 2f
                        val centerY = params.y + view.height / 2f
                        val dismissCenterX = dm.widthPixels / 2f
                        val dismissCenterY = dm.heightPixels - dp(86).toFloat()
                        val distSq = (centerX - dismissCenterX) * (centerX - dismissCenterX) +
                            (centerY - dismissCenterY) * (centerY - dismissCenterY)
                        val hit = distSq < dp(68) * dp(68)
                        if (hit != overDismiss) {
                            overDismiss = hit
                            updateDismissTargetHighlight(hit)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    hideDismissTarget()
                    if (!moved) {
                        onOrbTap()
                    } else if (overDismiss) {
                        view.visibility = View.GONE
                        hideStatusPill()
                        onOrbDismissed()
                    } else {
                        // Snap softly to nearest horizontal screen edge
                        val mid = dm.widthPixels / 2
                        params.x = if (params.x + view.width / 2 < mid) dp(8)
                        else dm.widthPixels - view.width - dp(8)
                        try {
                            windowManager.updateViewLayout(view, params)
                        } catch (_: Exception) {
                        }
                    }
                    overDismiss = false
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    hideDismissTarget()
                    overDismiss = false
                    true
                }
                else -> false
            }
        }
    }

    private fun showDismissTarget() {
        mainHandler.post {
            if (dismissView != null) {
                dismissView?.visibility = View.VISIBLE
                return@post
            }
            try {
                val size = dp(60)
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#DD111827"))
                    setStroke(dp(2), colorMuted)
                }
                dismissBg = bg
                val target = FrameLayout(context).apply {
                    background = bg
                    elevation = dp(10).toFloat()
                }
                val xText = TextView(context).apply {
                    text = "✕"
                    textSize = 22f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(colorText)
                    gravity = Gravity.CENTER
                }
                target.addView(
                    xText,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
                val params = WindowManager.LayoutParams(
                    size,
                    size,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = dp(56)
                }
                windowManager.addView(target, params)
                dismissView = target
            } catch (e: Exception) {
                Log.w(TAG, "Failed to show dismiss target", e)
            }
        }
    }

    private fun updateDismissTargetHighlight(active: Boolean) {
        mainHandler.post {
            dismissBg?.setColor(if (active) Color.parseColor("#EEFB7185") else Color.parseColor("#DD111827"))
            dismissBg?.setStroke(dp(if (active) 3 else 2), if (active) Color.WHITE else colorMuted)
            val s = if (active) 1.18f else 1f
            dismissView?.animate()?.scaleX(s)?.scaleY(s)?.setDuration(110L)?.start()
        }
    }

    private fun hideDismissTarget() {
        mainHandler.post {
            dismissView?.visibility = View.GONE
            dismissView?.scaleX = 1f
            dismissView?.scaleY = 1f
        }
    }

    fun updateOrbVisual(mode: String) {
        mainHandler.post {
            val accent = when (mode) {
                "LISTENING" -> colorEmerald
                "SPEAKING" -> colorEmerald
                "RUNNING" -> colorSky
                "SAFETY" -> colorCoral
                else -> colorCyan
            }
            orbBg?.setStroke(dp(if (mode == "IDLE") 2 else 3), accent)
            orbGlyph?.setTextColor(accent)
            orbGlyph?.text = when (mode) {
                "LISTENING" -> "●"
                "RUNNING" -> "◈"
                "SAFETY" -> "!"
                "SPEAKING" -> "◌"
                else -> "◉"
            }
        }
    }

    fun setPillTemporarilyHidden(hidden: Boolean) {
        mainHandler.post {
            pillView?.alpha = if (hidden) 0f else 1f
            orbView?.alpha = if (hidden) 0f else 1f
        }
    }

    fun showStatusPill(
        title: String,
        subtitle: String,
        accentHex: String = "#22D3EE",
        showStop: Boolean = true,
        showApproval: Boolean = false,
        approveLabel: String = "Approve",
        skipLabel: String = "Skip",
        showSkip: Boolean = true,
        progressFraction: Float = -1f,
        checklist: List<MissionChecklistItem> = emptyList(),
        autoExpandChecklist: Boolean = false,
    ) {
        mainHandler.post {
            ensurePill()
            val view = pillView ?: return@post
            val accent = try { Color.parseColor(accentHex) } catch (_: Exception) { colorCyan }

            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(colorObsidian)
                setStroke(dp(1) + 1, accent)
            }
            view.background = bg

            pillTitle?.text = title
            pillTitle?.setTextColor(accent)
            pillSub?.text = subtitle
            pillSub?.visibility = if (subtitle.isBlank()) View.GONE else View.VISIBLE

            // Progress bar
            val track = pillProgressTrack
            val fill = pillProgressFill
            if (track != null && fill != null) {
                if (progressFraction >= 0f) {
                    track.visibility = View.VISIBLE
                    val clamped = progressFraction.coerceIn(0.06f, 1f)
                    val lp = fill.layoutParams as? LinearLayout.LayoutParams
                    if (lp != null) {
                        lp.weight = clamped
                        fill.layoutParams = lp
                    }
                    val spacer = (track as? LinearLayout)?.getChildAt(1)
                    val slp = spacer?.layoutParams as? LinearLayout.LayoutParams
                    if (slp != null) {
                        slp.weight = (1f - clamped).coerceAtLeast(0f)
                        spacer.layoutParams = slp
                    }
                    fill.background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(99).toFloat()
                        setColor(accent)
                    }
                } else {
                    track.visibility = View.GONE
                }
            }

            // Expandable Step-by-Step Checklist
            if (autoExpandChecklist && checklist.isNotEmpty()) {
                checklistExpanded = true
            }
            if (checklist.isEmpty()) {
                checklistExpanded = false
                pillExpandBtn?.visibility = View.GONE
                pillChecklistBox?.visibility = View.GONE
            } else {
                pillExpandBtn?.visibility = View.VISIBLE
                pillExpandBtn?.text = if (checklistExpanded) "▴ Hide Steps" else "▾ ${checklist.size} Steps"
                renderChecklistRows(checklist)
                pillChecklistBox?.visibility = if (checklistExpanded) View.VISIBLE else View.GONE
            }

            approveBtn?.text = approveLabel
            skipBtn?.text = skipLabel
            approveBtn?.visibility = if (showApproval) View.VISIBLE else View.GONE
            skipBtn?.visibility = if (showApproval && showSkip) View.VISIBLE else View.GONE
            stopBtn?.visibility = if (showStop) View.VISIBLE else View.GONE
            pillActionsRow?.visibility = if (showStop || showApproval || checklist.isNotEmpty()) View.VISIBLE else View.GONE

            view.alpha = 1f
            view.visibility = View.VISIBLE
        }
    }

    private fun renderChecklistRows(checklist: List<MissionChecklistItem>) {
        val box = pillChecklistBox ?: return
        box.removeAllViews()
        checklist.forEach { item ->
            val rowColor = when (item.status) {
                "DONE" -> colorEmerald
                "RUNNING" -> colorCyan
                "SAFETY", "FAILED" -> colorCoral
                else -> colorMuted
            }
            val marker = when (item.status) {
                "DONE" -> "✓"
                "RUNNING" -> "▸"
                "SAFETY", "FAILED" -> "!"
                else -> "○"
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(3))
            }
            val badge = TextView(context).apply {
                text = "$marker"
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(rowColor)
                width = dp(18)
            }
            val label = TextView(context).apply {
                text = "${item.number}. ${item.title}"
                textSize = 11.5f
                typeface = if (item.status == "RUNNING") Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (item.status == "PENDING") colorMuted else colorText)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(badge)
            row.addView(label)
            box.addView(row)
        }
    }

    fun hideStatusPill() {
        mainHandler.post {
            pillView?.visibility = View.GONE
            checklistExpanded = false
        }
    }

    private fun ensurePill() {
        if (pillView != null) return
        try {
            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                elevation = dp(10).toFloat()
            }

            val title = TextView(context).apply {
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(colorCyan)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val sub = TextView(context).apply {
                textSize = 12f
                setTextColor(colorText)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            }

            // Slim progress bar track + weighted fill
            val progressTrack = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(4),
                ).apply { topMargin = dp(7) }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(99).toFloat()
                    setColor(Color.parseColor("#2A3447"))
                }
                visibility = View.GONE
            }
            val progressFill = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.2f)
            }
            val progressRest = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.8f)
            }
            progressTrack.addView(progressFill)
            progressTrack.addView(progressRest)

            val checklistBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(2), dp(6), dp(2), dp(2))
                visibility = View.GONE
            }

            // Tap header to expand/collapse steps
            val toggleExpand = {
                if (checklistBox.childCount > 0) {
                    checklistExpanded = !checklistExpanded
                    checklistBox.visibility = if (checklistExpanded) View.VISIBLE else View.GONE
                    pillExpandBtn?.text = if (checklistExpanded) "▴ Hide Steps" else "▾ ${checklistBox.childCount} Steps"
                }
            }
            title.setOnClickListener { toggleExpand() }
            sub.setOnClickListener { toggleExpand() }

            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, 0)
            }

            val expandBtn = buildMiniButton("▾ Steps", Color.parseColor("#182235"), colorCyan) {
                toggleExpand()
            }.apply { visibility = View.GONE }

            val flexSpace = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            }

            val approve = buildMiniButton("Approve", colorEmerald, Color.BLACK) { onApproveTap() }
            val skip = buildMiniButton("Skip", Color.parseColor("#1F2940"), colorText) { onSkipTap() }
            val stop = buildMiniButton("Stop", colorCoral, Color.BLACK) { onStopTap() }

            actions.addView(expandBtn)
            actions.addView(flexSpace)
            actions.addView(approve)
            actions.addView(space(dp(6)))
            actions.addView(skip)
            actions.addView(space(dp(6)))
            actions.addView(stop)

            root.addView(title)
            root.addView(sub)
            root.addView(progressTrack)
            root.addView(checklistBox)
            root.addView(actions)

            val dm = context.resources.displayMetrics
            val params = WindowManager.LayoutParams(
                (dm.widthPixels - dp(28)).coerceAtMost(dp(370)),
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(40)
            }

            windowManager.addView(root, params)
            pillView = root
            pillParams = params
            pillTitle = title
            pillSub = sub
            pillProgressTrack = progressTrack
            pillProgressFill = progressFill
            pillChecklistBox = checklistBox
            pillExpandBtn = expandBtn
            pillActionsRow = actions
            approveBtn = approve
            skipBtn = skip
            stopBtn = stop
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create status pill", e)
        }
    }

    private fun buildMiniButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        onClick: () -> Unit,
    ): TextView {
        return TextView(context).apply {
            text = label
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            minimumHeight = dp(34)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(12).toFloat()
                setColor(bgColor)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun space(widthPx: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(widthPx, 1)
    }

    /**
     * Smoothly glides the glowing Skydive pointer cursor from its previous spot to (xPx, yPx)
     * at the user's configured CursorSpeed, then pulses with an optional step badge.
     */
    fun flashTargetCursor(
        xPx: Float,
        yPx: Float,
        stepBadge: String = "",
        travelDurationMs: Long = 340L,
    ) {
        mainHandler.post {
            try {
                val size = dp(56)
                val ring = cursorView ?: FrameLayout(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#4418F2B2"))
                        setStroke(dp(3), colorCyan)
                    }
                    val badge = TextView(context).apply {
                        textSize = 13f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        setShadowLayer(4f, 0f, 1f, Color.BLACK)
                    }
                    cursorLabel = badge
                    addView(
                        badge,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                        ),
                    )
                }
                cursorLabel?.text = stepBadge
                val dm = context.resources.displayMetrics
                val startX = if (lastCursorX >= 0f) lastCursorX else dm.widthPixels / 2f
                val startY = if (lastCursorY >= 0f) lastCursorY else dm.heightPixels / 2f
                val targetLeft = (xPx - size / 2f).toInt()
                val targetTop = (yPx - size / 2f).toInt()

                val params = (cursorParams ?: WindowManager.LayoutParams(
                    size,
                    size,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                }).apply {
                    x = (startX - size / 2f).toInt()
                    y = (startY - size / 2f).toInt()
                }

                if (cursorView == null) {
                    windowManager.addView(ring, params)
                    cursorView = ring
                    cursorParams = params
                } else {
                    ring.visibility = View.VISIBLE
                    ring.alpha = 1f
                    ring.scaleX = 0.72f
                    ring.scaleY = 0.72f
                    windowManager.updateViewLayout(ring, params)
                }

                val glideMs = travelDurationMs.coerceIn(80L, 900L)
                val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = glideMs
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { va ->
                        val t = va.animatedValue as Float
                        params.x = ((startX + (xPx - startX) * t) - size / 2f).toInt()
                        params.y = ((startY + (yPx - startY) * t) - size / 2f).toInt()
                        try {
                            if (cursorView != null) windowManager.updateViewLayout(ring, params)
                        } catch (_: Exception) {
                        }
                    }
                }
                animator.start()

                lastCursorX = xPx
                lastCursorY = yPx

                mainHandler.postDelayed({
                    val sx = ObjectAnimator.ofFloat(ring, "scaleX", 0.65f, 1.38f)
                    val sy = ObjectAnimator.ofFloat(ring, "scaleY", 0.65f, 1.38f)
                    val alpha = ObjectAnimator.ofFloat(ring, "alpha", 1f, 0f)
                    AnimatorSet().apply {
                        playTogether(sx, sy, alpha)
                        duration = 460L
                        interpolator = DecelerateInterpolator()
                        start()
                    }
                }, (glideMs - 60L).coerceAtLeast(40L))

                mainHandler.postDelayed({
                    if (cursorView === ring) {
                        params.x = targetLeft
                        params.y = targetTop
                        ring.visibility = View.GONE
                    }
                }, glideMs + 500L)
            } catch (e: Exception) {
                Log.w(TAG, "Cursor ripple failed", e)
            }
        }
    }

    /**
     * Skydive Live Guide Mode:
     * Renders glowing numbered circles and hint labels directly over ANY open Android app,
     * plus a compact bottom action bar to hand off to autonomous execution ("Do It For Me").
     */
    fun showGuideCallouts(
        annotations: List<com.example.data.ai.LiveGuideAnnotation>,
        summary: String,
        onDoItForMe: () -> Unit,
        onDismiss: () -> Unit,
    ) {
        mainHandler.post {
            hideGuideCalloutsInternal()
            try {
                val dm = context.resources.displayMetrics
                annotations.forEach { ann ->
                    val circleSize = dp(58)
                    val cx = (ann.xPercent.coerceIn(0.06f, 0.94f) * dm.widthPixels).toInt()
                    val cy = (ann.yPercent.coerceIn(0.08f, 0.88f) * dm.heightPixels).toInt()

                    val container = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                    }
                    val circle = FrameLayout(context).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.parseColor("#3318F2B2"))
                            setStroke(dp(3), colorCyan)
                        }
                    }
                    val num = TextView(context).apply {
                        text = "${ann.stepNumber}"
                        textSize = 15f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                        setShadowLayer(4f, 0f, 1f, Color.BLACK)
                    }
                    circle.addView(num, FrameLayout.LayoutParams(circleSize, circleSize))

                    val badge = TextView(context).apply {
                        text = ann.label
                        textSize = 11f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.BLACK)
                        setPadding(dp(8), dp(3), dp(8), dp(3))
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(99).toFloat()
                            setColor(colorCyan)
                        }
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }

                    container.addView(circle, LinearLayout.LayoutParams(circleSize, circleSize))
                    container.addView(badge, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(4) })

                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT,
                    ).apply {
                        gravity = Gravity.TOP or Gravity.START
                        x = (cx - dp(44)).coerceIn(dp(6), (dm.widthPixels - dp(120)).coerceAtLeast(dp(6)))
                        y = (cy - circleSize / 2).coerceIn(dp(24), (dm.heightPixels - dp(120)).coerceAtLeast(dp(24)))
                    }
                    windowManager.addView(container, params)
                    guideViews.add(container)
                }

                // Bottom interactive bar: Summary + "Do It For Me" + "Dismiss"
                val bar = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    elevation = dp(12).toFloat()
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dp(20).toFloat()
                        setColor(colorObsidian)
                        setStroke(dp(2), colorCyan)
                    }
                }
                val title = TextView(context).apply {
                    text = "Guide Mode • ${annotations.size} hints"
                    textSize = 12.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(colorCyan)
                }
                val sub = TextView(context).apply {
                    text = summary
                    textSize = 12f
                    setTextColor(colorText)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(3), 0, dp(8))
                }
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                }
                val dismissBtn = buildMiniButton("Close", Color.parseColor("#1F2940"), colorText) {
                    hideGuideCallouts()
                    onDismiss()
                }
                val actBtn = buildMiniButton("Do It For Me", colorEmerald, Color.BLACK) {
                    hideGuideCallouts()
                    onDoItForMe()
                }
                row.addView(dismissBtn)
                row.addView(space(dp(8)))
                row.addView(actBtn)

                bar.addView(title)
                bar.addView(sub)
                bar.addView(row)

                val barParams = WindowManager.LayoutParams(
                    (dm.widthPixels - dp(28)).coerceAtMost(dp(380)),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = dp(48)
                }
                windowManager.addView(bar, barParams)
                guideViews.add(bar)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to render guide callouts", e)
            }
        }
    }

    fun hideGuideCallouts() {
        mainHandler.post { hideGuideCalloutsInternal() }
    }

    private fun hideGuideCalloutsInternal() {
        guideViews.forEach { v ->
            try {
                windowManager.removeView(v)
            } catch (_: Exception) {
            }
        }
        guideViews.clear()
    }

    fun destroy() {
        mainHandler.post {
            hideGuideCalloutsInternal()
            listOfNotNull(orbView, pillView, cursorView, dismissView).forEach { v ->
                try {
                    windowManager.removeView(v)
                } catch (_: Exception) {
                }
            }
            orbView = null
            pillView = null
            pillTitle = null
            pillSub = null
            pillProgressTrack = null
            pillProgressFill = null
            pillChecklistBox = null
            pillExpandBtn = null
            pillActionsRow = null
            approveBtn = null
            skipBtn = null
            stopBtn = null
            cursorView = null
            cursorLabel = null
            dismissView = null
            dismissBg = null
            orbParams = null
            pillParams = null
            cursorParams = null
        }
    }
}
