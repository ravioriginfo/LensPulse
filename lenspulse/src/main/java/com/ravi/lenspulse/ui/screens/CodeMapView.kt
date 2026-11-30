package com.ravi.lenspulse.ui.screens

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ravi.lenspulse.R
import com.ravi.lenspulse.insights.ClassStat
import com.ravi.lenspulse.insights.CodeMap
import com.ravi.lenspulse.insights.MethodStat
import com.ravi.lenspulse.model.TraceEntry
import com.ravi.lenspulse.ui.Host
import com.ravi.lenspulse.ui.ScreenData
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.kit.weight
import com.ravi.lenspulse.ui.widget.MiniMap
import com.ravi.lenspulse.ui.widget.durationColor

/**
 * Every function that ran, one card per class (same design as Live):
 *
 * ```
 *  ┌ ● class SplashActivity              ×6  186ms ⌄ ┐
 *  │ ┌─────────────────────────────────────────────┐ │
 *  │ │▌ fun onCreate()                       169ms │ │   zinc code block,
 *  │ │▌ fun initSdk()                         85ms │ │   heat bar per function
 *  │ └─────────────────────────────────────────────┘ │
 *  └─────────────────────────────────────────────────┘
 * ```
 * Tap a class to fold it, tap a function for who called it / what it called / its source,
 * long-press for its call tree. The minimap on the right jumps around.
 */
class CodeMapView(private val host: Host) {
    private val ui = host.ui
    private val collapsedClasses = HashSet<String>()
    private val openMethods = HashSet<String>()
    private var classes: List<ClassStat> = emptyList()
    private var maxAvg = 1L
    private var data: ScreenData? = null

    /** [card]: 0 top, 1 middle, 2 bottom, 3 single. [band]: code block 0 first, 1 middle, 2 last, 3 only. */
    private sealed class Row(val key: String, val card: Int, val band: Int) {
        class Head(val c: ClassStat, val collapsed: Boolean, card: Int) : Row("h" + c.name, card, -1)
        class Method(val m: MethodStat, card: Int, band: Int) : Row("m" + m.fullName, card, band)
        class Info(val m: MethodStat, card: Int, band: Int) : Row("i" + m.fullName, card, band)
    }

    private val adapter = Adapter()
    private val layout = LinearLayoutManager(ui.ctx)
    private val list = RecyclerView(ui.ctx).apply {
        layoutManager = layout
        adapter = this@CodeMapView.adapter
        itemAnimator = null
        setPadding(ui.dp(12), ui.dp(8), ui.dp(4), ui.dp(24))
        clipToPadding = false
    }
    private val mini = MiniMap(ui.ctx, ui).apply {
        setPadding(ui.dp(4), ui.dp(10), ui.dp(6), ui.dp(10))
        onJump = { row -> layout.scrollToPositionWithOffset(row, ui.dp(24)) }
    }
    private val empty = ui.empty("No code traced yet",
        "Apply the Gradle plugin  id(\"com.ravi.lenspulse\")  and use the app — every function that runs shows up here, grouped by class.")

    val view: View = LinearLayout(ui.ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        val frame = FrameLayout(ui.ctx)
        frame.addView(list, ui.frameMatch())
        frame.addView(empty, ui.frameMatch())
        addView(frame, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addView(mini, LinearLayout.LayoutParams(ui.dp(28), ViewGroup.LayoutParams.MATCH_PARENT))
    }

    init {
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = syncViewport()
        })
    }

    fun bind(d: ScreenData) {
        data = d
        classes = CodeMap.build(d.entries)
        maxAvg = classes.flatMap { it.methods }.maxOfOrNull { it.avgUs }?.coerceAtLeast(1) ?: 1
        render()
    }

    private fun render() {
        val out = ArrayList<Row>()
        classes.forEach { c ->
            val collapsed = c.name in collapsedClasses
            if (collapsed || c.methods.isEmpty()) {
                out.add(Row.Head(c, collapsed, 3))
                return@forEach
            }
            // Body rows of this card: each function, plus its context when opened.
            val body = ArrayList<Pair<MethodStat, Boolean>>() // (method, isInfo)
            c.methods.forEach { m ->
                body.add(m to false)
                if (m.fullName in openMethods) body.add(m to true)
            }
            out.add(Row.Head(c, false, 0))
            body.forEachIndexed { i, (m, info) ->
                val last = i == body.size - 1
                val card = if (last) 2 else 1
                val band = when {
                    body.size == 1 -> 3
                    i == 0 -> 0
                    last -> 2
                    else -> 1
                }
                out.add(if (info) Row.Info(m, card, band) else Row.Method(m, card, band))
            }
        }
        adapter.submitList(out) { syncViewport() }
        empty.visibility = if (out.isEmpty()) View.VISIBLE else View.GONE
        mini.setLines(out.map { r ->
            when (r) {
                is Row.Head -> MiniMap.Line(0, 0.62f, ui.text2, true)
                is Row.Method -> MiniMap.Line(1, 0.2f + 0.8f * (r.m.avgUs.toFloat() / maxAvg), heat(r.m), false)
                is Row.Info -> MiniMap.Line(2, 0.45f, ui.tint(ui.text3, 0.5f), false)
            }
        })
    }

    private fun syncViewport() {
        mini.setViewport(layout.findFirstVisibleItemPosition(), layout.findLastVisibleItemPosition())
    }

    private fun heat(m: MethodStat): Int {
        val ms = m.avgUs / 1000.0
        return if (ms < 4) ui.tint(ui.accent, 0.55f) else ui.durationColor(ms, m.mainThread)
    }

    private fun classHeat(c: ClassStat): Int {
        val ms = c.hottestUs / 1000.0
        return if (ms < 4) ui.accent else ui.durationColor(ms)
    }

    private fun code(vararg parts: Pair<String, Int>): CharSequence {
        val sb = SpannableStringBuilder()
        parts.forEach { (t, c) ->
            if (t.isEmpty()) return@forEach
            val s = sb.length
            sb.append(t)
            sb.setSpan(ForegroundColorSpan(c), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    private val keyword get() = ui.color(R.color.lp_tap)

    /** Shared card spacing: rows that close a card leave a gap before the next one. */
    private fun place(v: View, r: Row) {
        val lp = (v.layoutParams as? RecyclerView.LayoutParams)
            ?: RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = if (r.card >= 2) ui.dp(10) else 0
        v.layoutParams = lp
        v.background = ui.cardRow(r.card, r.band)
    }

    /** Padding for a row inside the zinc block, matching Live. */
    private fun codePadding(v: View, r: Row, left: Int) {
        val inset = ui.dp(Ui.BAND_INSET_DP)
        val pad = ui.dp(Ui.CODE_PAD_DP)
        val first = r.band == 0 || r.band == 3
        val last = r.band == 2 || r.band == 3
        v.setPadding(left, ui.dp(if (first) 9 else 3), inset + pad,
            ui.dp(if (last) 9 else 3) + if (last && r.card >= 2) inset else 0)
    }

    private inner class Adapter : ListAdapter<Row, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(a: Row, b: Row) = a.key == b.key
        override fun areContentsTheSame(a: Row, b: Row) = false
    }) {
        override fun getItemViewType(position: Int) = when (getItem(position)) {
            is Row.Head -> 0
            is Row.Method -> 1
            is Row.Info -> 2
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder = when (viewType) {
            0 -> HeadHolder()
            1 -> MethodHolder()
            else -> InfoHolder()
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val r = getItem(position)
            place(h.itemView, r)
            when (r) {
                is Row.Head -> (h as HeadHolder).bind(r)
                is Row.Method -> (h as MethodHolder).bind(r)
                is Row.Info -> (h as InfoHolder).bind(r)
            }
        }
    }

    /** `● class SplashActivity                 ×6  186ms  ⌄` — tap to fold. */
    private inner class HeadHolder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val dot = View(ui.ctx)
        private val title = ui.text("", Ui.T.Body, lines = 1).apply { typeface = ui.medium; textSize = 14f }
        private val meta = ui.text("", Ui.T.MonoSub).apply { gravity = Gravity.END; minWidth = ui.dp(Ui.TIME_COL_DP) }
        private val chevron = ImageView(ui.ctx).apply {
            setImageResource(R.drawable.lp_ic_collapse)
            imageTintList = android.content.res.ColorStateList.valueOf(ui.text3)
        }

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(dot, LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)).apply { rightMargin = ui.dp(4) })
                addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(meta, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = ui.dp(8) })
                addView(chevron, LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)).apply { leftMargin = ui.dp(6) })
            }
        }

        fun bind(r: Row.Head) {
            val c = r.c
            val inset = ui.dp(Ui.BAND_INSET_DP)
            itemView.setPadding(inset, ui.dp(14), inset, ui.dp(if (r.card == 3) 14 else 10))
            dot.background = ui.rounded(classHeat(c), 4)
            title.text = code("class  " to ui.text3, c.name to ui.text)
            meta.text = "×${c.calls}  ${Format.durationUs(c.totalUs)}"
            meta.setTextColor(if (c.hottestUs >= 16_000) ui.durationColor(c.hottestUs / 1000.0) else ui.text3)
            chevron.rotation = if (r.collapsed) -90f else 0f
            itemView.foreground = ui.ripple(null, 14)
            itemView.setOnClickListener {
                if (!collapsedClasses.add(c.name)) collapsedClasses.remove(c.name)
                render()
            }
        }
    }

    /** `▌ fun initSdk()                    ×1  85.8ms` — heat bar in the block's margin. */
    private inner class MethodHolder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val heatBar = View(ui.ctx)
        private val name = ui.text("", Ui.T.Mono, lines = 1)
        private val dur = ui.text("", Ui.T.MonoSub).apply { gravity = Gravity.END; minWidth = ui.dp(Ui.TIME_COL_DP) }

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // inset + 4 (bar starts) + 3 (bar) + 5 = inset + pad: name aligns with the header title.
                addView(heatBar, LinearLayout.LayoutParams(ui.dp(3), ui.dp(16)).apply { rightMargin = ui.dp(Ui.CODE_PAD_DP - 7) })
                addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(dur, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = ui.dp(8) })
            }
        }

        fun bind(r: Row.Method) {
            val m = r.m
            codePadding(itemView, r, ui.dp(Ui.BAND_INSET_DP) + ui.dp(4))
            val open = m.fullName in openMethods
            heatBar.background = ui.rounded(heat(m), 2)
            val (fn, suffix) = if (m.name.endsWith(" λ")) m.name.removeSuffix(" λ") to " λ" else m.name to ""
            name.text = code("fun " to keyword, fn to (if (open) ui.accent else ui.codeText), "()$suffix" to ui.codeGutter)
            name.textSize = 12.5f
            dur.text = (if (m.calls > 1) "×${m.calls}  " else "") + Format.durationUs(m.avgUs)
            val ms = m.avgUs / 1000.0
            dur.setTextColor(if (ms >= 16 && m.mainThread) ui.durationColor(ms) else ui.codeGutter)
            itemView.foreground = ui.ripple(null, 0)
            itemView.setOnClickListener {
                if (!openMethods.add(m.fullName)) openMethods.remove(m.fullName)
                render()
            }
            itemView.setOnLongClickListener { openTrace(m); true }
        }
    }

    /** Opened function: comment-style context, its source, and two actions — inside the code block. */
    private inner class InfoHolder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val lines = ui.text("", Ui.T.MonoSub, ui.codeGutter)
        private val actions = ui.row(Gravity.CENTER_VERTICAL)
        private val glimpse = com.ravi.lenspulse.ui.widget.CodeGlimpse(ui)
        private var shownKey: String? = null

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.VERTICAL
                addView(lines, ui.lp(match = true))
                addView(glimpse, ui.lp(match = true).apply { topMargin = ui.dp(8) })
                addView(actions, ui.lp(match = true).apply { topMargin = ui.dp(8) })
            }
        }

        /** Source of the function with its last run laid on top (re-drawn only when it ran again). */
        private fun showSource(m: MethodStat) {
            val key = m.fullName + "@" + m.lastTraceId
            if (key == shownKey) return
            shownKey = key
            val trace = data?.entries?.firstOrNull { it.id == m.lastTraceId } as? TraceEntry
            val node = trace?.root?.selfAndDescendants()?.lastOrNull { it.name == m.fullName }
            val snippet = com.ravi.lenspulse.code.CodeIndex.find(m.fullName)
            if (snippet != null) glimpse.show(snippet, node, walk = false, mainThread = m.mainThread)
            else glimpse.showMissing(m.fullName)
        }

        fun bind(r: Row.Info) {
            val m = r.m
            codePadding(itemView, r, ui.dp(Ui.BAND_INSET_DP) + ui.dp(Ui.CODE_PAD_DP))
            val start = data?.session?.startTime ?: m.firstAt
            val sb = SpannableStringBuilder()
            fun line(label: String, value: String?) {
                if (value.isNullOrEmpty()) return
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append("// ").append(label.padEnd(10))
                val s = sb.length
                sb.append(value)
                sb.setSpan(ForegroundColorSpan(ui.text2), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            line("called by", m.callers.joinToString(", ") { short(it, m.cls) + "()" })
            line("calls", m.callees.joinToString(", ") { short(it, m.cls) + "()" })
            line("on screen", m.screens.joinToString(" → "))
            line("via tap", m.taps.joinToString(", "))
            line("timing", "avg ${Format.durationUs(m.avgUs)} · max ${Format.durationUs(m.maxUs)}")
            val first = Format.offset(m.firstAt - start)
            val last = Format.offset(m.lastAt - start)
            line("ran", (if (first == last) "at $first" else "$first … $last") + if (!m.mainThread) " · background" else "")
            lines.text = sb
            showSource(m)
            actions.removeAllViews()
            fun chip(label: String, onClick: () -> Unit) = actions.addView(ui.text(label, Ui.T.Caption, ui.accent).apply {
                typeface = ui.medium
                background = ui.rounded(ui.tint(ui.accent, 0.12f), 12)
                setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5))
                setOnClickListener { onClick() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = ui.dp(6) })
            chip("Call tree") { openTrace(m) }
            chip("Logs during") {
                host.showTimeline(TimelineFilter(window = m.lastAt..(m.lastAt + (m.maxUs / 1000).coerceAtLeast(1) + 50),
                    windowLabel = "During ${m.fullName}()"))
            }
        }
    }

    /** Same class -> just the method; other class -> Class.method. */
    private fun short(full: String, cls: String): String {
        val (c, m) = CodeMap.split(full)
        return if (c == cls) m else full
    }

    private fun openTrace(m: MethodStat) {
        val d = data ?: return
        d.entries.firstOrNull { it.id == m.lastTraceId && it is TraceEntry }?.let(host::openDetail)
    }
}
