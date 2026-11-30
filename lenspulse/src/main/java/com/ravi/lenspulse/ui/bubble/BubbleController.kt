package com.ravi.lenspulse.ui.bubble

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.VelocityTracker
import android.view.ViewAnimationUtils
import com.ravi.lenspulse.LensPulse
import com.ravi.lenspulse.R
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.Health
import com.ravi.lenspulse.model.Severity
import com.ravi.lenspulse.ui.LensPanel
import com.ravi.lenspulse.ui.kit.Ui
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Floating bubble in a child window of the resumed activity (TYPE_APPLICATION_PANEL on the
 * activity's token), so no overlay permission is needed. Green = healthy, amber = warnings,
 * red = crash (this or the previous session). Drag anywhere, it snaps to the nearest edge;
 * drop it on the ✕ target at the bottom to hide it until LensPulse.showBubble() / a shake.
 */
class BubbleController(private val rt: LensPulseRuntime) {
    private val prefs = rt.app.getSharedPreferences("lenspulse", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var healthJob: Job? = null
    private var host: Activity? = null
    private var bubble: BubbleView? = null
    private var target: CloseTarget? = null
    private var params: WindowManager.LayoutParams? = null

    @Volatile
    private var hidden = prefs.getBoolean(KEY_HIDDEN, false)

    fun setHidden(h: Boolean) {
        hidden = h
        prefs.edit().putBoolean(KEY_HIDDEN, h).apply()
        main.post { refresh() }
    }

    private fun shouldShow() = rt.enabled && rt.config.showBubble && !hidden

    // ---- expanded panel (the bubble grows into this) --------------------------------------------
    private var expanded = false
    private var panel: LensPanel? = null
    private var panelRoot: View? = null
    private var panelLp: WindowManager.LayoutParams? = null

    private var animating = false
    /** Next bubble shown should "pop" back in (after the panel shrank into it). */
    private var popBubble = false

    /** Bubble -> panel: the bubble dips, then the panel grows out of the bubble's spot. */
    fun expand() {
        val a = host ?: return
        if (animating || expanded) return
        expanded = true
        val b = bubble
        if (b == null || !b.isAttachedToWindow) {
            attach(a)
            return
        }
        animating = true
        b.animate().scaleX(0.75f).scaleY(0.75f).alpha(0f).setDuration(110)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction {
                animating = false
                removeBubble(a)
                attach(a)
            }.start()
    }

    /** Panel -> bubble: the panel collapses into the bubble's spot, then the bubble pops back. */
    fun collapse(animate: Boolean = true) {
        val a = host ?: return
        if (animating) return
        val v = panel?.view
        val lp = panelLp
        if (!animate || v == null || lp == null || !v.isAttachedToWindow || !v.isLaidOut) {
            expanded = false
            removePanel(a)
            attach(a)
            return
        }
        animating = true
        val (cx, cy) = bubbleCenterIn(lp)
        val from = hypot(maxOf(cx, v.width - cx).toFloat(), maxOf(cy, v.height - cy).toFloat())
        val reveal = ViewAnimationUtils.createCircularReveal(v, cx, cy, from, bubbleRadius())
        reveal.duration = 260
        reveal.interpolator = PathInterpolator(0.4f, 0f, 1f, 1f)
        v.animate().alpha(0f).setStartDelay(140).setDuration(120).start()
        reveal.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                v.visibility = View.INVISIBLE
                animating = false
                expanded = false
                popBubble = true
                removePanel(a)
                attach(a)
            }
        })
        reveal.start()
    }

    private val bubbleSizePx get() = (BUBBLE_DP * rt.app.resources.displayMetrics.density).toInt()

    private fun bubbleRadius() = (BUBBLE_DP / 2 - 6) * rt.app.resources.displayMetrics.density

    /** Where the bubble sits (or would sit), in the panel's own coordinates. */
    private fun bubbleCenterIn(panel: WindowManager.LayoutParams): Pair<Int, Int> {
        val size = bubbleSizePx
        val dm = rt.app.resources.displayMetrics
        val bx = params?.x ?: prefs.getInt(KEY_X, dm.widthPixels - size - size / 6)
        val by = params?.y ?: prefs.getInt(KEY_Y, (dm.heightPixels * 0.62f).toInt())
        return (bx + size / 2 - panel.x) to (by + size / 2 - panel.y)
    }

    /** Called on every activity resume. */
    fun attach(activity: Activity) {
        host = activity
        if (!shouldShow()) return
        val decor = activity.window?.decorView ?: return
        // The token exists only once the decor is attached; post until then.
        if (decor.windowToken == null) {
            decor.post { if (host === activity) attach(activity) }
            return
        }
        if (expanded) {
            showPanel(activity, decor)
            return
        }
        if (bubble != null) return
        val ui = Ui(activity)
        val view = BubbleView(activity, ui)
        val size = ui.dp(BUBBLE_DP)
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            token = decor.windowToken
            val dm = activity.resources.displayMetrics
            x = prefs.getInt(KEY_X, dm.widthPixels - size - ui.dp(8))
            y = prefs.getInt(KEY_Y, (dm.heightPixels * 0.62f).toInt())
            // Saved positions may come from another size / orientation: keep it fully on screen.
            x = x.coerceIn(0, (dm.widthPixels - size).coerceAtLeast(0))
            y = y.coerceIn(0, (dm.heightPixels - size).coerceAtLeast(0))
            title = "LensPulse"
        }
        val wm = activity.windowManager
        // The ✕ drop target lives (invisible, untouchable) *under* the bubble for the bubble's whole
        // life: dragging only fades it in. Adding windows mid-gesture is what made the first drag jerk.
        val t = CloseTarget(activity, ui).apply { alpha = 0f }
        val tlp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, ui.dp(160),
            WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM
            token = decor.windowToken
            title = "LensPulse target"
        }
        runCatching { wm.addView(t, tlp) }.onSuccess { target = t }
        runCatching { wm.addView(view, lp) }.onFailure { return }
        bubble = view
        params = lp
        view.setOnTouchListener(DragListener(activity, wm, view, lp, ui))
        if (popBubble) {
            popBubble = false
            view.scaleX = 0.4f
            view.scaleY = 0.4f
            view.alpha = 0f
            view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320)
                .setInterpolator(OvershootInterpolator(2.2f)).start()
        }
        healthJob = scope.launch {
            rt.store.health.collect { h -> view.setHealth(h, rt.previousCrash != null && !rt.previousCrashSeen) }
        }
    }

    fun detach(activity: Activity) {
        if (host !== activity) return
        removeViews(activity)
        host = null
    }

    fun refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { refresh() }
            return
        }
        val a = host ?: return
        if (shouldShow()) attach(a) else removeViews(a)
    }

    private fun removeViews(activity: Activity) {
        removeBubble(activity)
        removePanel(activity)
    }

    private fun removeBubble(activity: Activity) {
        healthJob?.cancel()
        healthJob = null
        bubble?.let { runCatching { activity.windowManager.removeViewImmediate(it) } }
        target?.let { runCatching { activity.windowManager.removeViewImmediate(it) } }
        bubble = null
        target = null
        params = null
    }

    private fun removePanel(activity: Activity) {
        panel?.destroy()
        panelRoot?.let { runCatching { activity.windowManager.removeViewImmediate(it) } }
        panel = null
        panelRoot = null
        panelLp = null
    }

    /**
     * The expanded box: a free-floating child window of the activity (event-box style). Drag it
     * by the header anywhere, resize from the corner grip, double-tap the header for compact/tall.
     * FLAG_NOT_TOUCH_MODAL keeps the app around it fully usable while you watch events arrive.
     */
    private fun showPanel(activity: Activity, decor: View) {
        if (panel != null) return
        val st = rt.panelState
        val ctx = LensPanel.themed(activity)
        val wm = activity.windowManager
        val ui = Ui(ctx)
        lateinit var lp: WindowManager.LayoutParams
        lateinit var root: View
        val screenW = { decor.width.takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels }
        val screenH = { decor.height.takeIf { it > 0 } ?: activity.resources.displayMetrics.heightPixels }
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(decor)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val topInset = insets?.top ?: ui.dp(24)
        val bottomInset = insets?.bottom ?: ui.dp(48)
        val minW = ui.dp(240)
        val minH = ui.dp(220)

        fun clamp() {
            lp.width = lp.width.coerceIn(minW, screenW())
            lp.height = lp.height.coerceIn(minH, screenH() - topInset - bottomInset)
            lp.x = lp.x.coerceIn(0, (screenW() - lp.width).coerceAtLeast(0))
            lp.y = lp.y.coerceIn(topInset, (screenH() - bottomInset - lp.height).coerceAtLeast(topInset))
        }

        fun save() {
            st.x = lp.x; st.y = lp.y; st.w = lp.width; st.h = lp.height
            prefs.edit().putInt(KEY_PX, lp.x).putInt(KEY_PY, lp.y)
                .putInt(KEY_PW, lp.width).putInt(KEY_PH, lp.height).apply()
        }

        var startX = 0
        var startY = 0
        var startW = 0
        var startH = 0
        var gesture = false
        val p = LensPanel(ctx, rt, LensPanel.Mode.FLOATING, object : LensPanel.Callbacks {
            override fun onClose() = collapse()

            override fun onFullscreen() {
                collapse(animate = false)
                LensPulse.open(activity)
            }

            override fun onMove(dx: Float, dy: Float, done: Boolean) {
                if (!gesture) { startX = lp.x; startY = lp.y; gesture = true }
                lp.x = startX + dx.toInt()
                lp.y = startY + dy.toInt()
                clamp()
                runCatching { wm.updateViewLayout(root, lp) }
                if (done) { gesture = false; save() }
            }

            override fun onResize(dx: Float, dy: Float, done: Boolean) {
                if (!gesture) { startW = lp.width; startH = lp.height; gesture = true }
                lp.width = startW + dx.toInt()
                lp.height = startH + dy.toInt()
                clamp()
                runCatching { wm.updateViewLayout(root, lp) }
                if (done) { gesture = false; save() }
            }

            override fun onToggleSize() {
                val full = screenH() - topInset - bottomInset - ui.dp(16)
                val compact = (screenH() * 0.42f).toInt()
                lp.height = if (lp.height < full - ui.dp(40)) full else compact
                lp.y = if (lp.height == full) topInset + ui.dp(8) else lp.y
                clamp()
                runCatching { wm.updateViewLayout(root, lp) }
                save()
            }
        })
        root = BackFrame(ctx) { if (!p.onBack()) collapse() }.apply {
            addView(p.view, android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT))
        }
        val margin = ui.dp(10)
        lp = WindowManager.LayoutParams(
            if (st.w > 0) st.w else prefs.getInt(KEY_PW, minOf(screenW() - margin * 2, ui.dp(520))),
            if (st.h > 0) st.h else prefs.getInt(KEY_PH, (screenH() * 0.6f).toInt()),
            WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            token = decor.windowToken
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            title = "LensPulse panel"
        }
        lp.x = if (st.w > 0) st.x else prefs.getInt(KEY_PX, margin)
        lp.y = if (st.w > 0) st.y else prefs.getInt(KEY_PY, screenH() - bottomInset - lp.height - margin)
        clamp()
        runCatching { wm.addView(root, lp) }.onFailure { expanded = false; return }
        panel = p
        panelRoot = root
        panelLp = lp
        p.start()
        root.isFocusableInTouchMode = true
        root.requestFocus()
        // Grow out of the bubble: a circular reveal centred where the bubble was, plus a slight
        // scale from that same point, so the eye follows bubble → panel.
        val v = p.view
        v.visibility = View.INVISIBLE
        v.doOnLaidOut {
            if (panel !== p) return@doOnLaidOut
            val (cx, cy) = bubbleCenterIn(lp)
            v.pivotX = cx.toFloat().coerceIn(0f, v.width.toFloat())
            v.pivotY = cy.toFloat().coerceIn(0f, v.height.toFloat())
            v.scaleX = 0.94f
            v.scaleY = 0.94f
            val to = hypot(maxOf(cx, v.width - cx).toFloat(), maxOf(cy, v.height - cy).toFloat())
            val reveal = ViewAnimationUtils.createCircularReveal(v, cx, cy, bubbleRadius(), to)
            reveal.duration = 340
            reveal.interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            v.visibility = View.VISIBLE
            reveal.start()
            v.animate().scaleX(1f).scaleY(1f).setDuration(340)
                .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        }
    }

    /** Runs [block] once the view has a size (immediately if it already has one). */
    private inline fun View.doOnLaidOut(crossinline block: () -> Unit) {
        if (isLaidOut && width > 0) {
            block()
            return
        }
        viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (width == 0) return
                viewTreeObserver.removeOnGlobalLayoutListener(this)
                block()
            }
        })
    }

    /** Root of the panel window: routes Back to the panel (leave session → Insights → shrink). */
    @SuppressLint("ViewConstructor")
    private class BackFrame(context: Context, private val onBack: () -> Unit) : android.widget.FrameLayout(context) {
        private var backCallback: Any? = null

        override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
            if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                if (event.action == android.view.KeyEvent.ACTION_UP) onBack()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                val cb = android.window.OnBackInvokedCallback { onBack() }
                findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
                backCallback = cb
            }
        }

        override fun onDetachedFromWindow() {
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                (backCallback as? android.window.OnBackInvokedCallback)?.let {
                    findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it)
                }
            }
            super.onDetachedFromWindow()
        }
    }

    /**
     * Bubble drag. Seamless by construction: nothing is added or removed mid-gesture, the drag
     * starts from where the finger is when it crosses the slop (no jump), positions follow raw
     * touch coordinates 1:1, a fling picks the edge, and near ✕ the bubble is pulled in.
     */
    private inner class DragListener(
        private val activity: Activity,
        private val wm: WindowManager,
        private val view: BubbleView,
        private val lp: WindowManager.LayoutParams,
        private val ui: Ui,
    ) : View.OnTouchListener {
        private val slop = ViewConfiguration.get(activity).scaledTouchSlop
        private val minFling = ViewConfiguration.get(activity).scaledMinimumFlingVelocity * 4
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private var hot = false
        private var velocity: VelocityTracker? = null
        private var settle: android.animation.Animator? = null

        private fun screenW() = activity.window?.decorView?.width?.takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels
        private fun screenH() = activity.window?.decorView?.height?.takeIf { it > 0 } ?: activity.resources.displayMetrics.heightPixels

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            // Velocity in screen space (the window itself moves under the finger).
            val screenEvent = MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    settle?.cancel()
                    velocity?.recycle()
                    velocity = VelocityTracker.obtain().apply { addMovement(screenEvent) }
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    dragging = false
                    hot = false
                    view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(screenEvent)
                    if (!dragging && hypot(e.rawX - downX, e.rawY - downY) > slop) {
                        dragging = true
                        // Rebase: the bubble starts moving from here, without jumping by the slop.
                        downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                        view.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start()
                        target?.animate()?.alpha(1f)?.setDuration(160)?.start()
                    }
                    if (dragging) move(e.rawX, e.rawY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    velocity?.addMovement(screenEvent)
                    velocity?.computeCurrentVelocity(1000)
                    val vx = velocity?.xVelocity ?: 0f
                    val vy = velocity?.yVelocity ?: 0f
                    velocity?.recycle()
                    velocity = null
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    target?.animate()?.alpha(0f)?.setDuration(180)?.start()
                    target?.hot = false
                    if (!dragging) {
                        if (e.actionMasked == MotionEvent.ACTION_UP) expand()
                    } else if (hot) {
                        dismiss()
                    } else {
                        snap(vx, vy)
                    }
                }
            }
            screenEvent.recycle()
            return true
        }

        /** Centre of the drawn ✕, measured from the target view itself (robust to nav bars). */
        private fun targetCenter(): Pair<Int, Int> {
            val t = target
            if (t != null && t.isAttachedToWindow && t.height > 0) {
                val loc = IntArray(2)
                t.getLocationOnScreen(loc)
                return loc[0] + t.width / 2 to loc[1] + t.height - ui.dp(CloseTarget.CENTER_FROM_BOTTOM_DP)
            }
            return screenW() / 2 to screenH() - ui.dp(CloseTarget.CENTER_FROM_BOTTOM_DP)
        }

        private fun move(rawX: Float, rawY: Float) {
            val fx = startX + (rawX - downX).toInt()
            val fy = startY + (rawY - downY).toInt()
            val (tx, ty) = targetCenter()
            val nearTarget = hypot((fx + lp.width / 2 - tx).toFloat(), (fy + lp.height / 2 - ty).toFloat()) < ui.dp(72)
            if (nearTarget != hot) {
                hot = nearTarget
                target?.hot = nearTarget
            }
            // Magnet: inside the zone the bubble sits on ✕; outside it follows the finger 1:1.
            lp.x = if (hot) tx - lp.width / 2 else fx
            lp.y = if (hot) ty - lp.height / 2 else fy
            runCatching { wm.updateViewLayout(view, lp) }
        }

        /** Spring to the nearest edge (or the one flung toward), staying clear of the bars. */
        private fun snap(vx: Float, vy: Float) {
            val w = screenW()
            val h = screenH()
            val margin = ui.dp(8)
            val goRight = when {
                abs(vx) > minFling -> vx > 0
                else -> lp.x + lp.width / 2 > w / 2
            }
            val toX = if (goRight) w - lp.width - margin else margin
            // Carry a little of the vertical fling so it feels thrown, not teleported.
            val projectedY = lp.y + (vy * 0.12f).toInt()
            val toY = projectedY.coerceIn(ui.dp(56), h - lp.height - ui.dp(72))
            val fromX = lp.x
            val fromY = lp.y
            settle = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 380
                interpolator = OvershootInterpolator(0.9f)
                addUpdateListener {
                    val f = it.animatedValue as Float
                    lp.x = (fromX + (toX - fromX) * f).toInt()
                    lp.y = (fromY + (toY - fromY) * f).toInt()
                    if (view.isAttachedToWindow) runCatching { wm.updateViewLayout(view, lp) }
                }
                start()
            }
            prefs.edit().putInt(KEY_X, toX).putInt(KEY_Y, toY).apply()
        }

        private fun dismiss() {
            view.animate().scaleX(0f).scaleY(0f).alpha(0f).setDuration(180)
                .setInterpolator(AccelerateInterpolator())
                .withEndAction {
                    setHidden(true)
                    android.widget.Toast.makeText(activity,
                        "LensPulse bubble hidden · shake or call LensPulse.showBubble()",
                        android.widget.Toast.LENGTH_SHORT).show()
                }.start()
        }
    }

    private companion object {
        const val KEY_X = "bubble_x"
        const val KEY_Y = "bubble_y"
        const val KEY_HIDDEN = "bubble_hidden"
        /** Bubble window size; the disc is this minus a 6dp margin for the badge and press pulse. */
        const val BUBBLE_DP = 60
        const val KEY_PX = "panel_x"
        const val KEY_PY = "panel_y"
        const val KEY_PW = "panel_w"
        const val KEY_PH = "panel_h"
    }
}

/** Circle with a health ring and an issue count. Calm by default: it only animates on new issues. */
@SuppressLint("ViewConstructor")
class BubbleView(context: Context, private val ui: Ui) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    private val oval = RectF()
    private var color = ui.accent
    private var issues = 0
    private var pulse = 0f

    init {
        elevation = ui.dpf(6f)
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                val inset = ui.dp(4)
                outline.setOval(inset, inset, view.width - inset, view.height - inset)
            }
        }
        contentDescription = "Open LensPulse"
    }

    fun setHealth(h: Health, previousCrash: Boolean) {
        val newColor = when {
            h.crashes > 0 || previousCrash -> ui.error
            h.level == Severity.WARN -> ui.warn
            else -> ui.accent
        }
        val grew = h.issues > issues
        color = newColor
        issues = h.issues
        if (grew) {
            android.animation.ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 900
                addUpdateListener { pulse = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        invalidate()
    }

    /**
     * Same mark as the panel header: a solid disc with the white pulse glyph. The disc colour is
     * the app's health (green / amber / red); a small red badge counts issues.
     */
    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy) - ui.dpf(6f)
        if (pulse > 0f) {
            paint.color = ui.tint(color, 0.35f * pulse)
            c.drawCircle(cx, cy, r + ui.dpf(5f) * pulse, paint)
        }
        paint.color = color
        c.drawCircle(cx, cy, r, paint)
        ring.color = ui.tint(0xFFFFFFFF.toInt(), 0.85f)
        ring.strokeWidth = ui.dpf(1.5f)
        c.drawCircle(cx, cy, r, ring)
        // Pulse glyph.
        ring.color = 0xFFFFFFFF.toInt()
        ring.strokeWidth = ui.dpf(2.6f)
        ring.strokeCap = Paint.Cap.ROUND
        ring.strokeJoin = Paint.Join.ROUND
        val s = r * 0.55f
        c.drawPath(android.graphics.Path().apply {
            moveTo(cx - s, cy)
            lineTo(cx - s * 0.4f, cy)
            lineTo(cx - s * 0.15f, cy - s * 0.6f)
            lineTo(cx + s * 0.15f, cy + s * 0.6f)
            lineTo(cx + s * 0.4f, cy)
            lineTo(cx + s, cy)
        }, ring)
        if (issues > 0) {
            val label = if (issues > 99) "99+" else issues.toString()
            textPaint.color = 0xFFFFFFFF.toInt()
            textPaint.textSize = ui.dpf(11f)
            val br = maxOf(ui.dpf(9f), textPaint.measureText(label) / 2 + ui.dpf(4.5f))
            val bx = cx + r * 0.72f
            val by = cy - r * 0.72f
            paint.color = ui.error
            c.drawCircle(bx, by, br, paint)
            ring.color = ui.header
            ring.strokeWidth = ui.dpf(1.5f)
            c.drawCircle(bx, by, br, ring)
            c.drawText(label, bx, by - (textPaint.descent() + textPaint.ascent()) / 2, textPaint)
        }
    }
}

/** Bottom drop zone shown while dragging. */
@SuppressLint("ViewConstructor")
private class CloseTarget(context: Context, private val ui: Ui) : View(context) {
    companion object {
        const val CENTER_FROM_BOTTOM_DP = 64
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var hot = false
        set(v) {
            if (field != v) {
                field = v
                if (v) performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                invalidate()
            }
        }

    override fun onDraw(c: Canvas) {
        val shader = android.graphics.LinearGradient(0f, 0f, 0f, height.toFloat(),
            0, ui.color(R.color.lp_scrim), android.graphics.Shader.TileMode.CLAMP)
        paint.shader = shader
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        val cx = width / 2f
        val cy = height - ui.dpf(CENTER_FROM_BOTTOM_DP.toFloat())
        val r = ui.dpf(if (hot) 30f else 24f)
        paint.color = if (hot) ui.error else 0xCC222222.toInt()
        c.drawCircle(cx, cy, r, paint)
        paint.color = 0xFFFFFFFF.toInt()
        paint.strokeWidth = ui.dpf(2.5f)
        paint.strokeCap = Paint.Cap.ROUND
        val s = r * 0.35f
        c.drawLine(cx - s, cy - s, cx + s, cy + s, paint)
        c.drawLine(cx + s, cy - s, cx - s, cy + s, paint)
    }
}
