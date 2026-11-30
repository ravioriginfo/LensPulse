package com.ravi.lenspulse.ui.widget

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.ravi.lenspulse.R
import com.ravi.lenspulse.code.CodeIndex
import com.ravi.lenspulse.code.Snippet
import com.ravi.lenspulse.code.Syntax
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui

/**
 * The real source of a function, as written, with what happened at runtime laid on top:
 * a green marker + timing on each line whose call actually ran, and an optional "code walk" —
 * a highlight that steps through those lines in execution order, like stepping in a debugger.
 */
@SuppressLint("ViewConstructor")
class CodeGlimpse(private val ui: Ui) : LinearLayout(ui.ctx) {
    private val title = ui.text("", Ui.T.MonoSub, ui.text, lines = 1)
    private val location = ui.text("", Ui.T.Caption, ui.time, lines = 1)
    private val status = ui.text("", Ui.T.Caption, ui.text3, lines = 1)
    private val body = LinearLayout(ui.ctx).apply { orientation = VERTICAL }
    /** Visible rows by their line index in the snippet (focus mode hides some). */
    private val rows = LinkedHashMap<Int, Row>()
    private val main = Handler(Looper.getMainLooper())
    private var walkToken = 0

    private val palette = Syntax.Palette(
        text = ui.codeText,
        keyword = ui.color(R.color.lp_tap),
        string = ui.color(R.color.lp_ok),
        comment = ui.text3,
        number = ui.color(R.color.lp_code),
        call = ui.color(R.color.lp_info),
    )

    private inner class Row(val index: Int, src: CharSequence, number: Int) {
        val view = LinearLayout(ui.ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ui.dp(1), ui.dp(12), ui.dp(1))
        }
        val num: TextView = ui.text(number.toString(), Ui.T.Caption, ui.codeGutter).apply {
            typeface = ui.mono
            gravity = Gravity.END
            textSize = 10.5f
        }
        val dot = View(ui.ctx)
        val code: TextView = ui.text(src, Ui.T.Mono).apply { textSize = 12f; setHorizontallyScrolling(true) }
        val badge: TextView = ui.pill("", ui.accent).apply { visibility = View.GONE }

        init {
            view.addView(num, LayoutParams(ui.dp(30), ViewGroup.LayoutParams.WRAP_CONTENT))
            view.addView(dot, LayoutParams(ui.dp(6), ui.dp(6)).apply { leftMargin = ui.dp(6); rightMargin = ui.dp(8) })
            view.addView(code)
            view.addView(badge, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = ui.dp(10)
            })
        }

        fun mark(ran: Boolean, text: String?, color: Int) {
            dot.background = if (ran) ui.rounded(color, 3) else null
            badge.visibility = if (text != null) View.VISIBLE else View.GONE
            if (text != null) {
                badge.text = text
                badge.setTextColor(color)
                badge.background = ui.rounded(ui.tint(color, 0.14f), 6)
            }
        }

        fun active(on: Boolean) {
            view.background = if (on) ui.rounded(ui.tint(ui.accent, 0.16f), 4) else null
            num.setTextColor(if (on) ui.accent else ui.codeGutter)
        }
    }

    init {
        orientation = VERTICAL
        background = ui.rounded(ui.codeBg, 12, ui.codeLine)
        setPadding(0, ui.dp(8), 0, ui.dp(8))
        // Two calm lines: `fun setupButtons()   MainActivity.kt:33`, then the step being walked.
        val top = ui.row(Gravity.CENTER_VERTICAL, title, location)
        title.layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        location.setPadding(ui.dp(8), 0, 0, 0)
        val head = ui.column(top, status).apply { setPadding(ui.dp(12), 0, ui.dp(12), ui.dp(8)) }
        status.layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ui.dp(3) }
        addView(head, ui.lp(match = true))
        addView(View(ui.ctx).apply { setBackgroundColor(ui.codeLine) }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        addView(HorizontalScrollView(ui.ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(body)
            setPadding(0, ui.dp(6), 0, 0)
        }, ui.lp(match = true))
    }

    /**
     * Shows [snippet]; with [node], marks the lines whose calls ran and (if [walk]) steps through them.
     * [focus]: keep only the signature, the lines that ran (±1 line of context) and the closing line;
     * everything else folds into `⋯ n lines`, so a long function reads as just what happened.
     */
    fun show(snippet: Snippet, node: CallNode?, walk: Boolean, mainThread: Boolean = true, focus: Boolean = false) {
        walkToken++
        title.text = "fun " + CodeIndex.methodOf(node?.name ?: snippet.key) + "()"
        location.text = snippet.location
        body.removeAllViews()
        rows.clear()
        val steps = if (node != null) CodeIndex.walk(snippet, node) else emptyList()
        val last = snippet.lines.size - 1
        val visible: Set<Int> = if (focus && steps.isNotEmpty()) {
            buildSet {
                add(0)
                add(last)
                steps.forEach { (i, _) -> (i - 1..i + 1).forEach { if (it in 0..last) add(it) } }
            }
        } else if (focus) {
            (0..minOf(5, last)).toSet() + last // nothing matched: just the opening lines
        } else (0..last).toSet()
        var i = 0
        while (i <= last) {
            if (i in visible) {
                val r = Row(i, Syntax.highlight(snippet.lines[i], palette), snippet.line + i)
                rows[i] = r
                body.addView(r.view)
                i++
            } else {
                val start = i
                while (i <= last && i !in visible) i++
                val hidden = i - start
                if (hidden == 1) { // folding a single line saves nothing: show it
                    val r = Row(start, Syntax.highlight(snippet.lines[start], palette), snippet.line + start)
                    rows[start] = r
                    body.addView(r.view)
                } else {
                    body.addView(ui.text("⋯  $hidden lines", Ui.T.Caption, ui.tint(ui.text3, 0.7f)).apply {
                        typeface = ui.mono
                        setPadding(ui.dp(44), ui.dp(2), 0, ui.dp(2))
                    })
                }
            }
        }
        status.text = when {
            node == null -> ""
            steps.isEmpty() -> Format.durationUs(node.durUs)
            else -> "${steps.size} call${if (steps.size > 1) "s" else ""} · ${Format.durationUs(node.durUs)}"
        }
        status.setTextColor(if (node != null && node.durUs >= 16_000 && mainThread) ui.durationColor(node.durUs / 1000.0) else ui.text3)
        if (!walk) {
            steps.forEach { (idx, c) -> rows[idx]?.mark(true, label(c), colorFor(c, mainThread)) }
            return
        }
        // The walk: declaration → each call line in the order it ran → closing line.
        val token = walkToken
        val path = listOf(0 to null) + steps.map { it.first to it.second } + listOf(last to null)
        path.forEachIndexed { k, (idx, c) ->
            main.postDelayed({
                if (token != walkToken) return@postDelayed
                rows.values.forEach { it.active(false) }
                rows[idx]?.let { r ->
                    r.active(true)
                    if (c != null) {
                        r.mark(true, label(c), colorFor(c, mainThread))
                        // The step, readable without scrolling: "line 34 → onCartClicked() · 4.1ms"
                        status.text = "line ${snippet.line + idx} → ${CodeIndex.methodOf(c.name)}() · ${label(c)}"
                        status.setTextColor(colorFor(c, mainThread))
                    }
                }
                if (k == path.size - 1) main.postDelayed({ if (token == walkToken) rows.values.forEach { it.active(false) } }, 900)
            }, k * STEP_MS)
        }
    }

    fun showMissing(name: String) {
        walkToken++
        title.text = name
        location.text = ""
        status.text = ""
        body.removeAllViews()
        rows.clear()
        body.addView(ui.text(
            if (CodeIndex.available) "Source not found for this function (generated or library code)."
            else "Apply the LensPulse Gradle plugin to see your source here.",
            Ui.T.Sub, ui.text3).apply { setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(4)) })
    }

    private fun label(c: CallNode) = Format.durationUs(c.durUs) + if (c.count > 1) " ×${c.count}" else ""

    private fun colorFor(c: CallNode, main: Boolean): Int {
        val ms = c.durUs / 1000.0 / c.count.coerceAtLeast(1)
        return if (main && ms >= 16) ui.durationColor(ms) else ui.ok
    }

    override fun onDetachedFromWindow() {
        walkToken++
        main.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    companion object {
        const val STEP_MS = 420L
    }
}
