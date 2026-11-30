package com.ravi.lenspulse.ui

import android.content.Context
import android.content.Intent
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.ravi.lenspulse.R
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.Session
import com.ravi.lenspulse.ui.detail.DetailSheet
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.kit.weight
import com.ravi.lenspulse.ui.screens.FlowScreen
import com.ravi.lenspulse.ui.screens.InsightsScreen
import com.ravi.lenspulse.ui.screens.NetworkScreen
import com.ravi.lenspulse.ui.screens.SessionsScreen
import com.ravi.lenspulse.ui.screens.TimelineFilter
import com.ravi.lenspulse.ui.screens.TimelineScreen
import com.ravi.lenspulse.ui.share.ShareExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The LensPulse shell: header, five tabs, live data loop. Hosted either in the floating panel the
 * bubble expands into ([Mode.FLOATING]) or in LensPulseActivity ([Mode.FULLSCREEN]).
 * [context] must be themed with LpTheme (see [themed]).
 */
class LensPanel(
    context: Context,
    override val rt: LensPulseRuntime,
    private val mode: Mode,
    private val callbacks: Callbacks,
) : Host {

    enum class Mode { FLOATING, FULLSCREEN }

    interface Callbacks {
        /** Floating: shrink back to the bubble. Fullscreen: finish. */
        fun onClose()
        /** Floating only: switch to the fullscreen activity. */
        fun onFullscreen() {}
        /** Floating only: header dragged by (dx, dy) raw pixels since the gesture started. */
        fun onMove(dx: Float, dy: Float, done: Boolean) {}
        /** Floating only: corner grip dragged by (dx, dy) since the gesture started. */
        fun onResize(dx: Float, dy: Float, done: Boolean) {}
        /** Floating only: double-tap on the header toggles compact / tall. */
        fun onToggleSize() {}
    }

    override val ui = Ui(context)
    override val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override var data: ScreenData = ScreenData(emptyList(), rt.session, true, 0, rt.appPackages)
        private set

    private val state = rt.panelState
    private var snapshot: Pair<Session, List<PulseEntry>>? = null
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var backBtn: View
    private lateinit var clearBtn: View
    private lateinit var content: FrameLayout
    private lateinit var nav: com.ravi.lenspulse.ui.kit.TabStrip

    private val screens = LinkedHashMap<Int, Screen>()
    /** Detail pages pushed on top of the current tab (inside the same view). */
    private val pages = ArrayList<View>()
    private lateinit var stack: FrameLayout
    private var current: Screen? = null
    private lateinit var timeline: TimelineScreen
    private lateinit var flow: FlowScreen
    private var loop: Job? = null

    val view: View = build()

    private fun build(): View {
        val root = LinearLayout(ui.ctx).apply {
            orientation = LinearLayout.VERTICAL
            if (mode == Mode.FLOATING) {
                background = ui.rounded(ui.bg, 16, ui.line)
                clipToOutline = true
            } else {
                setBackgroundColor(ui.bg)
            }
        }

        // Header: [logo] Title / one-line status ............ [⋯] [⤢] [⌄]
        title = ui.text("Live session", Ui.T.Body, lines = 1).apply { typeface = ui.medium }
        subtitle = ui.text("", Ui.T.Caption, lines = 1)
        backBtn = ui.icon(R.drawable.lp_ic_back, ui.text, 18) { backToLive() }.apply { visibility = View.GONE }
        clearBtn = View(ui.ctx) // kept for visibility toggling; the action lives in the ⋯ menu
        val titles = ui.column(title, ui.space(2), subtitle).apply { weight(1f) }
        // The logo is the same mark as the bubble: tapping it shrinks the box back into the bubble.
        val logo = logo().apply {
            contentDescription = "Shrink LensPulse"
            if (mode == Mode.FLOATING) {
                background = ui.ripple(null, 20)
                setOnClickListener { callbacks.onClose() }
            }
        }
        val bar = ui.row(Gravity.CENTER_VERTICAL, backBtn, logo, titles)
        (titles.layoutParams as LinearLayout.LayoutParams).leftMargin = ui.dp(10)
        bar.setBackgroundColor(ui.header)
        lateinit var more: View
        more = ui.icon(R.drawable.lp_ic_more, ui.text2, 18) { showMenu(more) }
        bar.addView(more)
        if (mode == Mode.FLOATING) {
            bar.addView(ui.icon(R.drawable.lp_ic_fullscreen, ui.text2, 18) { callbacks.onFullscreen() })
            bar.setPadding(ui.dp(12), ui.dp(6), ui.dp(4), ui.dp(6))
            dragToMove(bar)
        } else {
            bar.addView(ui.icon(R.drawable.lp_ic_close, ui.text, 20) { callbacks.onClose() })
            bar.setPadding(ui.dp(14), ui.dp(6), ui.dp(4), ui.dp(6))
        }
        root.addView(bar, ui.lp(match = true))

        nav = com.ravi.lenspulse.ui.kit.TabStrip(ui, listOf(
            R.id.lp_tab_flow to "Flow",
            R.id.lp_tab_timeline to "Timeline",
            R.id.lp_tab_network to "Network",
            R.id.lp_tab_sessions to "Sessions",
            R.id.lp_tab_insights to "Insights",
        ))
        root.addView(nav, ui.lp(match = true))
        root.addView(ui.divider())

        content = FrameLayout(ui.ctx)
        stack = FrameLayout(ui.ctx)
        val body = FrameLayout(ui.ctx).apply {
            addView(content, ui.frameMatch())
            addView(stack, ui.frameMatch())
        }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        timeline = TimelineScreen(this)
        flow = FlowScreen(this)
        screens[R.id.lp_tab_insights] = InsightsScreen(this)
        screens[R.id.lp_tab_timeline] = timeline
        screens[R.id.lp_tab_flow] = flow
        screens[R.id.lp_tab_network] = NetworkScreen(this)
        screens[R.id.lp_tab_sessions] = SessionsScreen(this)
        screens.values.forEach { content.addView(it.view, ui.frameMatch()); it.view.visibility = View.GONE }
        nav.setOnItemSelectedListener { id -> clearPages(); select(id) }
        nav.setOnItemReselectedListener { clearPages() }
        if (mode == Mode.FLOATING) {
            // Corner grip: drag to resize the box.
            val wrap = FrameLayout(ui.ctx)
            wrap.addView(root, ui.frameMatch())
            wrap.addView(resizeGrip(), FrameLayout.LayoutParams(ui.dp(32), ui.dp(32), Gravity.BOTTOM or Gravity.END))
            return wrap
        }
        return root
    }

    /** Green disc with the pulse glyph: same mark as the bubble, so the eye connects them. */
    private fun logo(): View = object : View(ui.ctx) {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: android.graphics.Canvas) {
            val r = width / 2f
            p.style = android.graphics.Paint.Style.FILL
            p.color = ui.accent
            c.drawCircle(r, r, r, p)
            p.style = android.graphics.Paint.Style.STROKE
            p.color = ui.color(R.color.lp_on_accent)
            p.strokeWidth = ui.dpf(2f)
            p.strokeCap = android.graphics.Paint.Cap.ROUND
            p.strokeJoin = android.graphics.Paint.Join.ROUND
            val s = r * 0.55f
            c.drawPath(android.graphics.Path().apply {
                moveTo(r - s, r); lineTo(r - s * 0.4f, r); lineTo(r - s * 0.15f, r - s * 0.6f)
                lineTo(r + s * 0.15f, r + s * 0.6f); lineTo(r + s * 0.4f, r); lineTo(r + s, r)
            }, p)
        }
    }.apply { layoutParams = LinearLayout.LayoutParams(ui.dp(30), ui.dp(30)) }

    /** Header = drag handle for the whole box; double-tap toggles compact / tall. */
    private fun dragToMove(v: View) {
        var downX = 0f
        var downY = 0f
        var moving = false
        var lastTap = 0L
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; moving = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moving && kotlin.math.hypot(dx, dy) > ui.dp(6)) moving = true
                    if (moving) callbacks.onMove(dx, dy, false)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moving) {
                        callbacks.onMove(e.rawX - downX, e.rawY - downY, true)
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - lastTap < 300) callbacks.onToggleSize()
                        lastTap = now
                    }
                }
            }
            true
        }
    }

    private fun resizeGrip(): View = object : View(ui.ctx) {
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = android.graphics.Paint.Cap.ROUND
        }
        override fun onDraw(c: android.graphics.Canvas) {
            p.color = ui.text2
            p.strokeWidth = ui.dpf(2f)
            val w = width.toFloat()
            val h = height.toFloat()
            val m = ui.dpf(7f)
            c.drawLine(w - m, h - ui.dpf(17f), w - ui.dpf(17f), h - m, p)
            c.drawLine(w - m, h - ui.dpf(11f), w - ui.dpf(11f), h - m, p)
        }
    }.apply {
        var x0 = 0f
        var y0 = 0f
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY }
                MotionEvent.ACTION_MOVE -> callbacks.onResize(e.rawX - x0, e.rawY - y0, false)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> callbacks.onResize(e.rawX - x0, e.rawY - y0, true)
            }
            true
        }
    }

    private fun pushPage(v: View) {
        pages.add(v)
        stack.addView(v, ui.frameMatch())
        v.translationX = ui.dpf(24f)
        v.alpha = 0f
        v.animate().translationX(0f).alpha(1f).setDuration(150).start()
    }

    private fun popPage(): Boolean {
        if (pages.isEmpty()) return false
        stack.removeView(pages.removeAt(pages.size - 1))
        return true
    }

    private fun clearPages() {
        pages.clear()
        stack.removeAllViews()
    }

    /** System-bar insets (fullscreen only; the floating box positions itself inside them). */
    fun applyInsets(left: Int, top: Int, right: Int, bottom: Int) {
        view.setPadding(left, top, right, bottom)
    }

    private fun showMenu(anchor: View) {
        val m = android.widget.PopupMenu(ui.ctx, anchor)
        m.menu.add(0, 1, 0, "Share session")
        if (data.live) m.menu.add(0, 2, 1, "Clear live session")
        if (mode == Mode.FLOATING) m.menu.add(0, 3, 2, "Hide bubble")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> share()
                2 -> clearLive()
                3 -> { callbacks.onClose(); rt.bubble.setHidden(true) }
            }
            true
        }
        m.show()
    }

    fun start() {
        rt.previousCrashSeen = true
        scope.launch(Dispatchers.IO) { com.ravi.lenspulse.code.CodeIndex.load(ui.ctx.applicationContext) }
        val tab = state.tab.takeIf { it in screens } ?: R.id.lp_tab_flow
        nav.selectedItemId = tab
        select(tab) // no-op if the listener already selected it
        val snapId = state.snapshotId
        if (snapId != null) {
            rt.repo.list().firstOrNull { it.id == snapId }?.let { openSession(it) }
        }
        loop = scope.launch {
            rt.store.version.collect {
                if (snapshot == null) refresh()
                delay(250) // at most 4 renders / second, however noisy the app is
            }
        }
    }

    fun destroy() {
        loop?.cancel()
        scope.cancel()
    }

    /** Back: leave a past session, then go to Flow, then close. Returns true if consumed. */
    fun onBack(): Boolean = when {
        popPage() -> true
        snapshot != null -> { backToLive(); true }
        nav.selectedItemId != R.id.lp_tab_flow -> { nav.selectedItemId = R.id.lp_tab_flow; true }
        else -> false
    }

    private fun select(id: Int) {
        val s = screens[id] ?: return
        state.tab = id
        if (current === s) return
        current?.view?.visibility = View.GONE
        current = s
        s.view.visibility = View.VISIBLE
        s.bind(data)
        s.onShown()
    }

    private fun refresh() {
        // Emission order != happened-at order (coalesced traces, logcat batches): sort once here.
        val entries = rt.store.snapshot().sortedBy { it.time }
        data = ScreenData(entries, rt.writer.current, true, System.currentTimeMillis(), rt.appPackages)
        render()
    }

    private fun render() {
        val d = data
        if (d.live) {
            title.text = "Live session"
            subtitle.text = "● ${Format.duration(d.now - d.session.startTime)} · ${Format.count(d.entries.size)} events · ${d.session.device}"
            subtitle.setTextColor(ui.ok)
        } else {
            title.text = Format.day(d.session.startTime)
            subtitle.text = (if (d.session.crashed) "Crashed · " else "") +
                "${Format.duration(d.session.durationMs)} · ${Format.count(d.entries.size)} events · ${d.session.appVersion}"
            subtitle.setTextColor(if (d.session.crashed) ui.error else ui.text3)
        }
        backBtn.visibility = if (d.live) View.GONE else View.VISIBLE
        clearBtn.visibility = if (d.live) View.VISIBLE else View.GONE
        current?.bind(d)
    }

    // ---- Host ----------------------------------------------------------------------------------

    override fun openDetail(e: PulseEntry) {
        lateinit var page: View
        page = DetailSheet.build(this, e) { if (pages.lastOrNull() === page) popPage() }
        pushPage(page)
    }

    override fun showTimeline(filter: TimelineFilter) {
        clearPages()
        timeline.setFilter(filter)
        nav.selectedItemId = R.id.lp_tab_timeline
    }

    override fun openSession(s: Session, focusCrash: Boolean) {
        if (s.id == rt.session.id) {
            backToLive()
            return
        }
        scope.launch {
            val entries = withContext(Dispatchers.IO) { rt.repo.load(s.id).sortedBy { it.time } }
            snapshot = s to entries
            state.snapshotId = s.id
            data = ScreenData(entries, s, false, s.lastTime, rt.appPackages)
            timeline.setFilter(TimelineFilter())
            flow.resetExpansion()
            clearPages()
            nav.selectedItemId = R.id.lp_tab_flow
            render()
            if (focusCrash) entries.lastOrNull { it is CrashEntry }?.let(::openDetail)
        }
    }

    private fun backToLive() {
        if (snapshot == null) return
        snapshot = null
        state.snapshotId = null
        timeline.setFilter(TimelineFilter())
        flow.resetExpansion()
        refresh()
    }

    private fun clearLive() {
        rt.clearLive()
        refresh()
    }

    private fun share() {
        val d = data
        scope.launch {
            val intent: Intent? = withContext(Dispatchers.IO) {
                runCatching { ShareExporter.export(ui.ctx, rt, d) }.getOrNull()
            }
            intent?.let { ui.ctx.startActivity(Intent.createChooser(it, "Share session")) }
        }
    }

    companion object {
        /** Our own Material theme on top of whatever theme the host app uses. */
        fun themed(base: Context): Context = android.view.ContextThemeWrapper(base, R.style.LpTheme)
    }
}
