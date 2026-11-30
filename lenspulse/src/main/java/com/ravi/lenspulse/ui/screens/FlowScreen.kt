package com.ravi.lenspulse.ui.screens

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ravi.lenspulse.R
import com.ravi.lenspulse.insights.Chapter
import com.ravi.lenspulse.insights.FlowStory
import com.ravi.lenspulse.insights.Step
import com.ravi.lenspulse.insights.StepKind
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.TraceEntry
import com.ravi.lenspulse.ui.Host
import com.ravi.lenspulse.ui.Screen
import com.ravi.lenspulse.ui.ScreenData
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.kit.weight
import com.ravi.lenspulse.ui.widget.durationColor

/**
 * The session as a story: one card per screen, in order.
 *
 * ```
 *  ┌ 1  SplashActivity                     0.9s  ⌄ ┐
 *  │ ● Opened                              182ms  │
 *  │   initSdk · loadRemoteConfig · goToMain       │
 *  │ ● Tapped "Next"                        24ms   │
 *  │   onNext · loadHeroImage                      │
 *  └───────────────────────────────────────────────┘
 * ```
 * Only the current screen is open; earlier ones collapse to a one-line summary. Tap a card's
 * header to open/close it, tap a step for its call tree, long-press a step for its logs.
 */
class FlowScreen(private val host: Host) : Screen {
    private val ui = host.ui
    /** Steps whose call tree is open. */
    private val openSteps = HashSet<String>()
    /** Chapters the user opened/closed by hand (index → open); others follow the default. */
    private val chapterOverride = HashMap<Int, Boolean>()
    private var lastData: ScreenData? = null
    private var stick = true
    private val adapter = Adapter()
    private val list = RecyclerView(ui.ctx)
    private val layout = LinearLayoutManager(ui.ctx).apply { stackFromEnd = true }
    private val empty = ui.empty("No flow yet", "Open screens and tap around — each screen becomes a card here.")

    private val codeMap = CodeMapView(host)
    private val liveCode = LiveCodeView(host)
    /** 0 = Story, 1 = Live, 2 = Code map. */
    private var mode = 0
    private val segs = listOf(ui.text("Story", Ui.T.Sub), ui.text("Live", Ui.T.Sub), ui.text("Code map", Ui.T.Sub))
    private val hint = ui.text("", Ui.T.Caption, lines = 1)
    private lateinit var flowFrame: View

    override val view: View = buildView()

    // ---- model -> rows -------------------------------------------------------------------------

    /** Where a row sits inside its card, so the card background is continuous across rows. */
    private enum class Pos { TOP, MIDDLE, BOTTOM, SINGLE }

    private sealed class Row(val key: String) {
        abstract val pos: Pos

        class Head(val c: Chapter, val open: Boolean, override val pos: Pos) : Row("h${c.index}")
        class Summary(val c: Chapter, override val pos: Pos) : Row("m${c.index}")
        class StepRow(val s: Step, k: String, val screen: String?, val expanded: Boolean, override val pos: Pos) : Row(k)
        /** [band]: position in the step's zinc code block (0 first, 1 middle, 2 last, 3 only). */
        class Tree(val t: TraceEntry, val n: CallNode, val depth: Int, k: String, override val pos: Pos, val band: Int = 1, val screen: String? = null) : Row(k)
    }

    private fun isOpen(c: Chapter, last: Boolean) = chapterOverride[c.index] ?: (last || c.crashed)

    private fun rows(chapters: List<Chapter>): List<Row> {
        val out = ArrayList<Row>()
        chapters.forEachIndexed { ci, c ->
            val open = isOpen(c, ci == chapters.size - 1)
            val body = ArrayList<Row>()
            if (!open) {
                if (c.steps.isNotEmpty()) body.add(Row.Summary(c, Pos.MIDDLE))
            } else {
                c.steps.forEach { s ->
                    val key = "s${c.index}.${s.time}.${s.kind}"
                    val expanded = key in openSteps
                    body.add(Row.StepRow(s, key, c.screen?.name, expanded, Pos.MIDDLE))
                    if (expanded) {
                        val tree = ArrayList<Row>()
                        s.traces.forEach { t -> addTree(tree, t, t.root, 0, "$key/${t.id}") }
                        // One code block per opened step.
                        tree.forEachIndexed { i, r ->
                            r as Row.Tree
                            val band = when {
                                tree.size == 1 -> 3
                                i == 0 -> 0
                                i == tree.size - 1 -> 2
                                else -> 1
                            }
                            body.add(Row.Tree(r.t, r.n, r.depth, r.key, r.pos, band, c.screen?.name))
                        }
                    }
                }
            }
            out.add(Row.Head(c, open, if (body.isEmpty()) Pos.SINGLE else Pos.TOP))
            body.forEachIndexed { i, r ->
                out.add(if (i == body.size - 1) withPos(r, Pos.BOTTOM) else r)
            }
        }
        return out
    }

    private fun withPos(r: Row, p: Pos): Row = when (r) {
        is Row.Head -> Row.Head(r.c, r.open, p)
        is Row.Summary -> Row.Summary(r.c, p)
        is Row.StepRow -> Row.StepRow(r.s, r.key, r.screen, r.expanded, p)
        is Row.Tree -> Row.Tree(r.t, r.n, r.depth, r.key, p, r.band, r.screen)
    }

    private fun addTree(out: MutableList<Row>, t: TraceEntry, n: CallNode, depth: Int, key: String) {
        // Lambda wrappers say nothing: show what they call instead.
        if (n.name.endsWith(" λ") && n.children.isNotEmpty()) {
            n.children.forEachIndexed { i, c -> addTree(out, t, c, depth, "$key.$i") }
            return
        }
        out.add(Row.Tree(t, n, depth, key, Pos.MIDDLE))
        if (depth < 3) n.children.forEachIndexed { i, c -> addTree(out, t, c, depth + 1, "$key.$i") }
    }

    /** What a step ran, in one line: lifecycle boilerplate dropped, classes only where needed. */
    private fun chainText(s: Step, screen: String?): String {
        val names = FlowStory.readable(s.chain, screen)
            .filterNot { s.kind == StepKind.OPENED && it.substringAfterLast('.') in LIFECYCLE && s.chain.size > 1 }
            .ifEmpty { FlowStory.readable(s.chain, screen) }
        val shown = names.take(3).joinToString(" · ")
        val more = if (names.size > 3) "  +${names.size - 3}" else ""
        return shown + more
    }

    // ---- shell ---------------------------------------------------------------------------------

    private fun segmented(): View {
        val box = ui.row(Gravity.CENTER_VERTICAL, *segs.toTypedArray()).apply {
            background = ui.rounded(ui.surface, 10, ui.line)
            setPadding(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3))
        }
        segs.forEachIndexed { i, t ->
            t.typeface = ui.medium
            t.gravity = Gravity.CENTER
            t.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
            t.setOnClickListener { setMode(i) }
        }
        return ui.row(Gravity.CENTER_VERTICAL, box, hint.apply {
            setPadding(ui.dp(12), 0, 0, 0); weight(1f)
        }).apply { setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8)) }
    }

    private fun setMode(m: Int) {
        mode = m
        segs.forEachIndexed { i, t ->
            t.background = if (i == m) ui.rounded(ui.surface2, 8) else null
            t.setTextColor(if (i == m) ui.text else ui.text3)
        }
        hint.text = when (m) {
            1 -> "your code as it runs"
            2 -> "every function, by class"
            else -> "screen by screen"
        }
        flowFrame.visibility = if (m == 0) View.VISIBLE else View.GONE
        liveCode.view.visibility = if (m == 1) View.VISIBLE else View.GONE
        codeMap.view.visibility = if (m == 2) View.VISIBLE else View.GONE
        lastData?.let(::bind)
    }

    private fun buildView(): View {
        val root = LinearLayout(ui.ctx).apply { orientation = LinearLayout.VERTICAL }
        root.addView(segmented(), ui.lp(match = true))
        root.addView(ui.divider())
        list.layoutManager = layout
        list.adapter = adapter
        list.itemAnimator = null
        list.setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(20))
        list.clipToPadding = false
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                stick = !rv.canScrollVertically(1)
            }
        })
        val frame = FrameLayout(ui.ctx)
        frame.addView(list, ui.frameMatch())
        frame.addView(empty, ui.frameMatch())
        flowFrame = frame
        val both = FrameLayout(ui.ctx).apply {
            addView(frame, ui.frameMatch())
            addView(liveCode.view, ui.frameMatch())
            addView(codeMap.view, ui.frameMatch())
        }
        root.addView(both, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setMode(0)
        return root
    }

    fun resetExpansion() {
        openSteps.clear()
        chapterOverride.clear()
        stick = true
    }

    override fun bind(data: ScreenData) {
        lastData = data
        when (mode) {
            1 -> liveCode.bind(data)
            2 -> codeMap.bind(data)
            else -> render()
        }
    }

    private fun render() {
        val d = lastData ?: return
        val chapters = FlowStory.build(d.entries, d.now)
        val r = rows(chapters)
        adapter.submitList(r) { if (stick && r.isNotEmpty()) list.scrollToPosition(r.size - 1) }
        empty.visibility = if (r.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun toggleChapter(c: Chapter, currentlyOpen: Boolean) {
        chapterOverride[c.index] = !currentlyOpen
        stick = false
        render()
    }

    private fun toggleStep(key: String) {
        if (!openSteps.add(key)) openSteps.remove(key)
        stick = false
        render()
    }

    // ---- card drawing --------------------------------------------------------------------------

    private fun cardBg(pos: Pos): GradientDrawable = GradientDrawable().apply {
        setColor(ui.surface)
        val r = ui.dpf(14f)
        cornerRadii = when (pos) {
            Pos.TOP -> floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            Pos.BOTTOM -> floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
            Pos.SINGLE -> floatArrayOf(r, r, r, r, r, r, r, r)
            Pos.MIDDLE -> FloatArray(8)
        }
    }

    /** Space between cards: rows that close a card add a bottom margin. */
    private fun applyCardSpacing(v: View, pos: Pos) {
        val lp = (v.layoutParams as? RecyclerView.LayoutParams)
            ?: RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = if (pos == Pos.BOTTOM || pos == Pos.SINGLE) ui.dp(10) else 0
        v.layoutParams = lp
        v.background = cardBg(pos)
    }

    private inner class Adapter : ListAdapter<Row, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(a: Row, b: Row) = a.key == b.key
        override fun areContentsTheSame(a: Row, b: Row) = false
    }) {
        override fun getItemViewType(position: Int) = when (getItem(position)) {
            is Row.Head -> 0
            is Row.Summary -> 1
            is Row.StepRow -> 2
            is Row.Tree -> 3
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder = when (viewType) {
            0 -> HeadHolder()
            1 -> SummaryHolder()
            2 -> StepHolder()
            else -> TreeHolder()
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val r = getItem(position)
            applyCardSpacing(h.itemView, r.pos)
            when (r) {
                is Row.Head -> (h as HeadHolder).bind(r)
                is Row.Summary -> (h as SummaryHolder).bind(r)
                is Row.StepRow -> (h as StepHolder).bind(r)
                is Row.Tree -> (h as TreeHolder).bind(r)
            }
        }
    }

    /** `1  SplashActivity            0.9s  ⌄` — tap to open / close the card. */
    private inner class HeadHolder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val num = ui.text("", Ui.T.Caption, ui.color(R.color.lp_on_accent)).apply {
            typeface = ui.medium
            gravity = Gravity.CENTER
        }
        private val name = ui.text("", Ui.T.Body, lines = 1).apply { typeface = ui.medium; textSize = 15f }
        private val sub = ui.text("", Ui.T.Caption, lines = 1)
        private val dwell = ui.text("", Ui.T.Caption, ui.text2)
        private val chevron = ImageView(ui.ctx).apply {
            setImageResource(R.drawable.lp_ic_collapse)
            imageTintList = android.content.res.ColorStateList.valueOf(ui.text3)
        }

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(14), ui.dp(12), ui.dp(10), ui.dp(12))
                addView(num, LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)))
                addView(ui.column(name, ui.space(2), sub).apply { weight(1f) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = ui.dp(12) })
                addView(dwell, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = ui.dp(8) })
                addView(chevron, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { leftMargin = ui.dp(6) })
            }
        }

        fun bind(r: Row.Head) {
            val c = r.c
            val color = if (c.crashed) ui.error else ui.accent
            num.text = c.index.toString()
            num.background = ui.rounded(color, 11)
            name.text = c.title
            name.setTextColor(if (c.crashed) ui.error else ui.text)
            val s = c.screen
            sub.text = when {
                c.crashed -> "crashed here"
                s == null -> "app start"
                s.isFragment -> "in ${s.host}"
                else -> "activity"
            }
            sub.setTextColor(if (c.crashed) ui.error else ui.text3)
            dwell.text = Format.duration(c.dwellMs)
            chevron.rotation = if (r.open) 0f else -90f
            chevron.visibility = if (c.steps.isEmpty()) View.INVISIBLE else View.VISIBLE
            itemView.foreground = ui.ripple(null, 14)
            itemView.setOnClickListener { if (c.steps.isNotEmpty()) toggleChapter(c, r.open) }
        }
    }

    /** Collapsed card: `3 steps · 2 taps · 1 error · slowest 182ms`. */
    private inner class SummaryHolder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val text = ui.text("", Ui.T.Caption, ui.text3, lines = 1)

        init {
            (itemView as LinearLayout).apply {
                setPadding(ui.dp(48), 0, ui.dp(14), ui.dp(12))
                addView(text, ui.lp(match = true))
            }
        }

        fun bind(r: Row.Summary) {
            val steps = r.c.steps
            val taps = steps.count { it.kind == StepKind.TAP }
            val errors = steps.sumOf { it.errors } + steps.count { it.kind == StepKind.CRASH }
            val failed = steps.sumOf { it.failedRequests }
            val slowest = steps.maxOfOrNull { it.mainUs } ?: 0
            text.text = listOfNotNull(
                "${steps.size} step${if (steps.size != 1) "s" else ""}",
                if (taps > 0) "$taps tap${if (taps != 1) "s" else ""}" else null,
                if (errors > 0) "$errors error${if (errors != 1) "s" else ""}" else null,
                if (failed > 0) "$failed failed request${if (failed != 1) "s" else ""}" else null,
                if (slowest >= 16_000) "slowest ${Format.durationUs(slowest)}" else null,
            ).joinToString("  ·  ")
            text.setTextColor(if (errors > 0) ui.error else if (failed > 0) ui.warn else ui.text3)
            itemView.setOnClickListener { toggleChapter(r.c, false) }
        }
    }

    /**
     * ●  Tapped "Add to cart"                       4ms
     *    onCartClicked  ·  CartRepository.add
     *    1 error logged                              (only when something went wrong)
     */
    private inner class StepHolder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val dot = View(ui.ctx)
        private val title = ui.text("", Ui.T.Body, lines = 1)
        private val time = ui.text("", Ui.T.Caption).apply { gravity = Gravity.END }
        private val chain = ui.text("", Ui.T.Caption, ui.text2, lines = 1)
        private val issue = ui.text("", Ui.T.Caption, lines = 1)

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                setPadding(ui.dp(22), ui.dp(8), ui.dp(14), ui.dp(8))
                addView(dot, LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)).apply { topMargin = ui.dp(6) })
                val col = ui.column(
                    ui.row(Gravity.CENTER_VERTICAL, title.apply { weight(1f) },
                        time.apply { layoutParams = LinearLayout.LayoutParams(ui.dp(Ui.TIME_COL_DP), ViewGroup.LayoutParams.WRAP_CONTENT) }),
                    chain, issue,
                )
                (chain.layoutParams as? LinearLayout.LayoutParams)?.topMargin = ui.dp(2)
                chain.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = ui.dp(3) }
                issue.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = ui.dp(3) }
                addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = ui.dp(14) })
            }
        }

        private fun dotColor(s: Step) = when (s.kind) {
            StepKind.CRASH, StepKind.EXIT -> ui.error
            StepKind.FREEZE -> ui.warn
            StepKind.TAP -> ui.color(R.color.lp_tap)
            StepKind.STAGE -> ui.accent
            StepKind.OPENED, StepKind.BACKGROUND -> ui.color(R.color.lp_screen)
        }

        fun bind(r: Row.StepRow) {
            val s = r.s
            dot.background = ui.rounded(dotColor(s), 4)
            title.text = when (s.kind) {
                StepKind.STAGE -> "◆  ${s.title}"
                else -> s.title
            }
            title.setTextColor(when (s.kind) {
                StepKind.CRASH, StepKind.EXIT -> ui.error
                StepKind.FREEZE -> ui.warn
                StepKind.STAGE -> ui.accent
                else -> ui.text
            })
            title.typeface = if (s.kind == StepKind.CRASH) ui.medium else android.graphics.Typeface.DEFAULT

            val ms = s.mainUs / 1000.0
            time.text = if (s.mainUs >= 1_000) Format.durationUs(s.mainUs) else ""
            time.setTextColor(if (s.slow) ui.durationColor(ms) else ui.text3)

            val c = chainText(s, r.screen)
            chain.visibility = if (c.isEmpty()) View.GONE else View.VISIBLE
            chain.text = if (s.traces.isNotEmpty()) (if (r.expanded) "▾ " else "▸ ") + c else c
            chain.typeface = ui.mono
            chain.textSize = 11.5f

            val problems = listOfNotNull(
                if (s.errors > 0) "${s.errors} error${if (s.errors > 1) "s" else ""} logged" else null,
                if (s.failedRequests > 0) "${s.failedRequests} of ${s.requests} request${if (s.requests > 1) "s" else ""} failed" else null,
            )
            issue.visibility = if (problems.isEmpty()) View.GONE else View.VISIBLE
            issue.text = problems.joinToString("  ·  ")
            issue.setTextColor(if (s.errors > 0) ui.error else ui.warn)

            itemView.foreground = ui.ripple(null, 0)
            itemView.setOnClickListener {
                if (s.traces.isNotEmpty()) toggleStep(r.key) else s.entry?.let(host::openDetail)
            }
            itemView.setOnLongClickListener {
                host.showTimeline(TimelineFilter(window = s.time..s.endTime,
                    windowLabel = "${s.title} · ${Format.duration(s.endTime - s.time)}"))
                true
            }
        }
    }

    /** Call tree under an open step: a zinc code block inside the card, timings in one column. */
    private inner class TreeHolder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val name: TextView = ui.text("", Ui.T.MonoSub, lines = 1)
        private val dur = ui.text("", Ui.T.MonoSub).apply { gravity = Gravity.END }

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(name.apply { weight(1f) })
                addView(dur, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = ui.dp(8) })
                dur.minWidth = ui.dp(Ui.TIME_COL_DP)
            }
        }

        fun bind(r: Row.Tree) {
            val cardPos = when (r.pos) { Pos.TOP -> 0; Pos.MIDDLE -> 1; Pos.BOTTOM -> 2; Pos.SINGLE -> 3 }
            itemView.background = ui.cardRow(cardPos, r.band)
            val inset = ui.dp(Ui.BAND_INSET_DP)
            val pad = ui.dp(Ui.CODE_PAD_DP)
            val first = r.band == 0 || r.band == 3
            val last = r.band == 2 || r.band == 3
            itemView.setPadding(
                inset + pad + ui.dp(16) * r.depth,
                ui.dp(if (first) 9 else 3),
                inset + pad,
                ui.dp(if (last) 9 else 3) + if (last && cardPos >= 2) inset else 0,
            )
            val n = r.n
            // The card already names the screen: drop its class from its own functions.
            val clean = n.name.removeSuffix(" λ")
            val shown = if (r.screen != null && clean.startsWith(r.screen + ".")) clean.removePrefix(r.screen + ".") else clean
            name.text = (if (r.depth == 0) "" else "└ ") + shown + "()" +
                if (!r.t.mainThread && r.depth == 0) "  · ${r.t.thread}" else ""
            name.setTextColor(if (r.depth == 0) ui.codeText else ui.text2)
            name.textSize = 11.5f
            val ms = n.durUs / 1000.0 / n.count.coerceAtLeast(1)
            dur.text = (if (n.count > 1) "×${n.count}  " else "") + Format.durationUs(n.durUs)
            dur.textSize = 11.5f
            dur.setTextColor(if (ms >= 16 && r.t.mainThread) ui.durationColor(ms) else ui.codeGutter)
            itemView.setOnClickListener { host.openDetail(r.t) }
        }
    }

    private companion object {
        /** Lifecycle entry points: every screen has them, so they say little in a step's summary. */
        val LIFECYCLE = setOf("onCreate", "onStart", "onResume", "onCreateView", "onViewCreated", "onPostCreate")
    }
}
