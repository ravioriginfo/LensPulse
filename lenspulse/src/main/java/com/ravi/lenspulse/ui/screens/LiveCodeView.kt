package com.ravi.lenspulse.ui.screens

import android.animation.ValueAnimator
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ravi.lenspulse.R
import com.ravi.lenspulse.model.AnrEntry
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.model.TapEntry
import com.ravi.lenspulse.model.TraceEntry
import com.ravi.lenspulse.ui.Host
import com.ravi.lenspulse.ui.ScreenData
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.widget.durationColor

/**
 * Live code console: your code, as it runs. Every trigger (screen, tap, stage) is a line, and the
 * functions it ran stream in underneath as indented `fun` lines with their timings — new lines
 * flash in like an editor's active line. Requests, warnings and crashes appear inline as comments.
 */
class LiveCodeView(private val host: Host) {
    private val ui = host.ui
    private val seen = HashSet<String>()
    private var primed = false
    private var paused = false
    private var stick = true
    private var data: ScreenData? = null
    private var burst = 0

    data class Line(
        val key: String,
        val time: Long,
        val indent: Int,
        val text: CharSequence,
        val right: String,
        val rightColor: Int,
        val gutter: Int?,
        val header: Boolean,
        val entry: PulseEntry?,
        val node: CallNode? = null,
        /** 0 = card top, 1 = middle, 2 = bottom, 3 = single-row card. */
        val pos: Int = 1,
        /** Position in the card's zinc code block: 0 first, 1 middle, 2 last, 3 only, -1 not code. */
        val band: Int = -1,
        /** Header dot colour (the card's kind); null for code rows. */
        val dot: Int? = null,
    )

    private val adapter = Adapter()
    private val layout = LinearLayoutManager(ui.ctx).apply { stackFromEnd = true }
    private val list = RecyclerView(ui.ctx).apply {
        layoutManager = layout
        adapter = this@LiveCodeView.adapter
        itemAnimator = null
        setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(16))
        clipToPadding = false
        addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                stick = !rv.canScrollVertically(1)
            }
        })
    }
    private val live = ui.text("● LIVE", Ui.T.Caption, ui.accent).apply { typeface = ui.medium }
    private val pause = ui.text("Pause", Ui.T.Caption, ui.text2).apply {
        typeface = ui.medium
        setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4))
        background = ui.rounded(ui.surface, 10, ui.line)
        setOnClickListener { togglePause() }
    }
    private val empty = ui.empty("Waiting for code…", "Use the app — functions appear here the moment they run.")

    // Editor pane: the source of the code that just ran, walked line by line.
    private val glimpse = com.ravi.lenspulse.ui.widget.CodeGlimpse(ui)
    private var follow = true
    private var focusedKey: String? = null
    private val followChip = ui.text("Follow", Ui.T.Caption, ui.accent).apply {
        typeface = ui.medium
        setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(4))
        background = ui.rounded(ui.tint(ui.accent, 0.12f), 10)
        visibility = View.GONE
        setOnClickListener {
            follow = true
            visibility = View.GONE
            focusedKey = null
            data?.let(::bind)
        }
    }

    private fun focus(t: TraceEntry, n: CallNode) {
        val key = "${t.id}/${n.name}"
        if (key == focusedKey) return
        focusedKey = key
        val snippet = com.ravi.lenspulse.code.CodeIndex.find(n.name)
        if (snippet != null) glimpse.show(snippet, n, walk = true, mainThread = t.mainThread, focus = true)
        else glimpse.showMissing(n.name)
    }

    private fun pin(t: TraceEntry, n: CallNode) {
        follow = false
        followChip.visibility = View.VISIBLE
        focusedKey = null
        focus(t, n)
    }

    val view: View = LinearLayout(ui.ctx).apply {
        orientation = LinearLayout.VERTICAL
        val bar = ui.row(Gravity.CENTER_VERTICAL, live, View(ui.ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }, followChip, pause).apply { setPadding(ui.dp(14), ui.dp(6), ui.dp(12), ui.dp(6)) }
        (followChip.layoutParams as LinearLayout.LayoutParams).rightMargin = ui.dp(6)
        addView(bar, ui.lp(match = true))
        // Editor: as tall as the focused code needs, never more than 45% — the stream gets the rest.
        addView(object : android.widget.ScrollView(ui.ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val parentH = (parent as? View)?.height ?: 0
                val cap = if (parentH > 0) (parentH * 0.45f).toInt() else ui.dp(280)
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
            }
        }.apply {
            addView(glimpse)
            setPadding(ui.dp(10), 0, ui.dp(10), ui.dp(8))
            clipToPadding = false
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val frame = FrameLayout(ui.ctx)
        frame.addView(list, ui.frameMatch())
        frame.addView(empty, ui.frameMatch())
        addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = startBlink()
            override fun onViewDetachedFromWindow(v: View) { live.removeCallbacks(blinkTick) }
        })
    }

    /**
     * "● LIVE" dims once a second while shown. A posted toggle (not an infinite animator) so the
     * UI thread still goes idle — Espresso / UiAutomator in the host app keep working.
     */
    private val blinkTick = object : Runnable {
        var dim = false
        override fun run() {
            dim = !dim
            live.alpha = if (dim && !paused && data?.live != false) 0.35f else 1f
            live.postDelayed(this, 1_000)
        }
    }

    private fun startBlink() {
        live.removeCallbacks(blinkTick)
        live.postDelayed(blinkTick, 1_000)
    }

    private fun togglePause() {
        paused = !paused
        pause.text = if (paused) "Resume" else "Pause"
        live.text = if (paused) "❚❚ PAUSED" else "● LIVE"
        live.setTextColor(if (paused) ui.warn else ui.accent)
        if (!paused) data?.let(::bind)
    }

    fun bind(d: ScreenData) {
        if (paused && primed) return
        data = d
        if (!d.live) {
            live.text = "◼ RECORDED"
            live.setTextColor(ui.text3)
        } else if (!paused) {
            live.text = "● LIVE"
            live.setTextColor(ui.accent)
        }
        val lines = lines(d)
        // Many new lines at once (e.g. returning to the tab): no flashing, just show them.
        burst = lines.count { it.key !in seen }
        if (!primed) {
            // Don't flash the whole history on first open: only what arrives from now on.
            lines.forEach { seen.add(it.key) }
            primed = true
        }
        adapter.submitList(lines) { if (stick && lines.isNotEmpty()) list.scrollToPosition(lines.size - 1) }
        if (follow) {
            // Follow mode: walk the most recent main-thread code that has source.
            d.entries.asReversed().asSequence().filterIsInstance<TraceEntry>()
                .firstOrNull { it.mainThread && com.ravi.lenspulse.code.CodeIndex.find(it.root.name) != null }
                ?.let { focus(it, it.root) }
                ?: if (focusedKey == null) glimpse.showMissing("Waiting for code") else Unit
        }
        empty.visibility = if (lines.isEmpty()) View.VISIBLE else View.GONE
    }

    // ---- building lines ------------------------------------------------------------------------

    private val keyword get() = ui.color(R.color.lp_tap)

    private fun span(vararg parts: Pair<String, Int>): CharSequence {
        val sb = SpannableStringBuilder()
        parts.forEach { (t, c) ->
            if (t.isEmpty()) return@forEach // zero-length spans make the framework log errors
            val s = sb.length
            sb.append(t)
            sb.setSpan(ForegroundColorSpan(c), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    /**
     * Focus: only code. One block per trigger (screen opened, tap) with the functions it ran;
     * stages, crashes and freezes as markers. Logs and network live in Timeline / Network.
     */
    private fun lines(d: ScreenData): List<Line> {
        val out = ArrayList<Line>()
        var screen: String? = null
        for (e in d.entries.takeLast(2_000)) {
            when (e) {
                is ScreenEntry -> {
                    screen = e.name
                    out.add(Line("s${e.id}", e.time, 0,
                        span(e.name to ui.text, "  opened" to ui.text3),
                        "", 0, null, true, e, dot = ui.color(R.color.lp_screen)))
                }
                is TapEntry -> out.add(Line("t${e.id}", e.time, 0,
                    span("Tapped  " to ui.text3, e.title.removeSurrounding("\"") to ui.text),
                    "", 0, null, true, e, dot = keyword))
                is StageEntry -> out.add(Line("g${e.id}", e.time, 0,
                    span(e.name to ui.accent), "", 0, null, true, e, dot = ui.accent))
                is TraceEntry -> if (e.mainThread) {
                    // A lone sub-millisecond call with nothing under it is noise.
                    if (e.root.durUs >= QUICK_US || e.root.children.isNotEmpty()) {
                        addNode(out, e, e.root, 0, "c${e.id}", screen)
                    }
                } else {
                    addBackground(out, e, screen)
                }
                is CrashEntry -> out.add(Line("x${e.id}", e.time, 0,
                    span(e.rootCause.type.substringAfterLast('.') to ui.error,
                        (e.rootCause.message?.let { ": $it" } ?: "") to ui.text2),
                    "", 0, ui.error, true, e, dot = ui.error))
                is AnrEntry -> out.add(Line("a${e.id}", e.time, 0,
                    span((if (e.severe) "Not responding " else "UI froze ") to ui.text2,
                        Format.duration(e.blockedMs) to ui.warn),
                    "", 0, ui.warn, true, e, dot = ui.warn))
                else -> Unit // logs, network, lifecycle: other tabs
            }
        }
        return cards(out.takeLast(400))
    }

    /** Header lines start a card; everything until the next header sits inside it. */
    private fun cards(lines: List<Line>): List<Line> {
        val out = ArrayList<Line>(lines.size)
        var i = 0
        while (i < lines.size) {
            var j = i + 1
            while (j < lines.size && !lines[j].header) j++
            val size = j - i
            // Code rows of this card (everything except a leading header) form one zinc block.
            val codeStart = if (lines[i].header) i + 1 else i
            val codeCount = j - codeStart
            for (k in i until j) {
                val pos = when {
                    size == 1 -> 3
                    k == i -> 0
                    k == j - 1 -> 2
                    else -> 1
                }
                val band = when {
                    k < codeStart -> -1
                    codeCount == 1 -> 3
                    k == codeStart -> 0
                    k == j - 1 -> 2
                    else -> 1
                }
                out.add(lines[k].copy(pos = pos, band = band))
            }
            i = j
        }
        return out
    }

    /** Background work: one line per root, `⇢ io · fetch()  ×3   1.7s`. */
    private fun addBackground(out: MutableList<Line>, t: TraceEntry, screen: String?) {
        if (t.root.durUs < QUICK_US && t.root.children.isEmpty()) return
        val n = meaningful(t.root)
        out.add(Line("b${t.id}", t.time, 1,
            span("⇢ " to ui.text3, t.thread.take(16) + "  " to ui.text3, short(n.name, screen) to ui.text2,
                "()" to ui.text3, (if (n.count > 1) "  ×${n.count}" else "") to ui.text3),
            Format.durationUs(t.root.durUs), ui.text3, null, false, t, n))
    }

    private fun meaningful(n: CallNode): CallNode =
        if (n.name.endsWith(" λ") && n.children.size == 1) meaningful(n.children[0]) else n

    /** Drop the class when the reader already knows it (current screen or the parent's class). */
    private fun short(name: String, context: String?): String {
        val clean = name.removeSuffix(" λ")
        val dot = clean.indexOf('.')
        if (dot <= 0) return clean
        val cls = clean.substring(0, dot)
        return if (cls == context) clean.substring(dot + 1) else clean
    }

    private fun addNode(out: MutableList<Line>, t: TraceEntry, n: CallNode, depth: Int, key: String, context: String?) {
        // Lambda wrappers: show what they run, at the same depth.
        if (n.name.endsWith(" λ") && n.children.isNotEmpty()) {
            n.children.forEachIndexed { i, c -> addNode(out, t, c, depth, "$key.$i", context) }
            return
        }
        val ms = n.durUs / 1000.0 / n.count.coerceAtLeast(1)
        val name = short(n.name, context)
        out.add(Line(key, n.startMs, depth,
            span(name to if (depth == 0) ui.text else ui.text2, "()" to ui.text3),
            (if (n.count > 1) "×${n.count}  " else "") + Format.durationUs(n.durUs),
            if (ms >= 16 && t.mainThread) ui.durationColor(ms) else ui.text3,
            null, false, t, n))
        if (depth >= MAX_DEPTH) return
        val cls = n.name.substringBefore('.')
        // Children: the ones that mattered get a line; quick leaves fold into one dim line.
        val (quick, shown) = n.children.partition { it.durUs < QUICK_US && it.children.isEmpty() }
        shown.take(8).forEachIndexed { i, c -> addNode(out, t, c, depth + 1, "$key.$i", cls) }
        val folded = quick.sumOf { it.count } + (shown.size - 8).coerceAtLeast(0) + n.dropped
        if (folded > 0) out.add(Line("$key.q", n.startMs, depth + 1,
            span("+$folded quick call${if (folded > 1) "s" else ""}" to ui.tint(ui.text3, 0.7f)),
            "", 0, null, false, t, null))
    }

    private companion object {
        /** Calls faster than this with nothing under them are folded away. */
        const val QUICK_US = 1_000L
        const val MAX_DEPTH = 3
    }

    // ---- rendering -----------------------------------------------------------------------------

    private inner class Adapter : ListAdapter<Line, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<Line>() {
        override fun areItemsTheSame(a: Line, b: Line) = a.key == b.key
        override fun areContentsTheSame(a: Line, b: Line) = a.right == b.right && a.text.toString() == b.text.toString()
    }) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder()
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) = (h as Holder).bind(getItem(position))
    }

    private inner class Holder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val dotView = View(ui.ctx)
        private val guide = IndentGuides()
        private val text: TextView = ui.text("", Ui.T.Mono, lines = 1)
        private val rightText = ui.text("", Ui.T.MonoSub).apply { gravity = Gravity.END }
        private val flashOverlay = android.graphics.drawable.ColorDrawable(0)

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                addView(dotView, LinearLayout.LayoutParams(ui.dp(8), ui.dp(8)).apply { rightMargin = ui.dp(4) })
                addView(guide, LinearLayout.LayoutParams(0, ui.dp(20)))
                addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(rightText, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { leftMargin = ui.dp(8) })
                rightText.minWidth = ui.dp(Ui.TIME_COL_DP)
                foreground = flashOverlay
            }
        }

        fun bind(l: Line) {
            val fill = l.gutter?.let { androidx.core.graphics.ColorUtils.compositeColors(ui.tint(it, 0.12f), ui.surface) }
                ?: ui.surface
            itemView.background = ui.cardRow(l.pos, l.band, fill)
            (itemView.layoutParams as RecyclerView.LayoutParams).bottomMargin = if (l.pos >= 2) ui.dp(10) else 0

            val inset = ui.dp(Ui.BAND_INSET_DP)
            val pad = ui.dp(Ui.CODE_PAD_DP)
            if (l.header) {
                // Title starts exactly where code starts: inset + pad = dot (8) + gap (4).
                dotView.visibility = View.VISIBLE
                dotView.background = ui.rounded(l.dot ?: ui.text3, 4)
                guide.depth = 0
                (guide.layoutParams as LinearLayout.LayoutParams).width = 0
                text.typeface = ui.medium
                text.textSize = 14f
                rightText.text = if (l.right.isEmpty()) Format.clock(l.time).substring(0, 8) else l.right
                rightText.setTextColor(if (l.right.isEmpty()) ui.text3 else l.rightColor)
                val bottom = if (l.pos == 3) 14 else 10
                itemView.setPadding(inset, ui.dp(14), inset + ui.dp(2), ui.dp(bottom))
            } else {
                dotView.visibility = View.GONE
                guide.depth = l.indent
                (guide.layoutParams as LinearLayout.LayoutParams).width = ui.dp(16) * l.indent
                text.typeface = ui.mono
                text.textSize = 12f
                rightText.text = l.right
                rightText.setTextColor(l.rightColor)
                val first = l.band == 0 || l.band == 3
                val last = l.band == 2 || l.band == 3
                val cardEnd = l.pos >= 2
                itemView.setPadding(
                    inset + pad,
                    ui.dp(if (first) 9 else 3),
                    inset + pad,
                    ui.dp(if (last) 9 else 3) + if (last && cardEnd) inset else 0,
                )
            }
            guide.requestLayout()
            text.text = l.text
            itemView.setOnClickListener {
                val t = l.entry
                if (l.node != null && t is TraceEntry) pin(t, l.node) else t?.let(host::openDetail)
            }
            if (seen.add(l.key) && burst < 8) flash()
            else { itemView.alpha = 1f; itemView.translationX = 0f; flashOverlay.color = 0 }
        }

        /** New line: slide in + an accent highlight that fades, like an editor's active line. */
        private fun flash() {
            itemView.alpha = 0f
            itemView.translationX = ui.dpf(10f)
            itemView.animate().alpha(1f).translationX(0f).setDuration(220).start()
            ValueAnimator.ofFloat(0.16f, 0f).apply {
                duration = 1_200
                addUpdateListener { flashOverlay.color = ui.tint(ui.accent, it.animatedValue as Float) }
                start()
            }
        }
    }

    /** Thin vertical indent guides, like an editor. */
    private inner class IndentGuides : View(ui.ctx) {
        var depth = 0
            set(v) { field = v; invalidate() }
        private val p = android.graphics.Paint().apply { strokeWidth = 1f }

        override fun onDraw(c: android.graphics.Canvas) {
            p.color = ui.codeLine
            for (i in 1..depth) {
                val x = ui.dpf(16f) * (i - 1) + ui.dpf(4f)
                c.drawLine(x, 0f, x, height.toFloat(), p)
            }
        }
    }
}
