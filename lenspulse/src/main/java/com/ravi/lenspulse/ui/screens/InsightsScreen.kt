package com.ravi.lenspulse.ui.screens

import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.ravi.lenspulse.insights.Insights
import com.ravi.lenspulse.insights.InsightsEngine
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.Kind
import com.ravi.lenspulse.model.TraceEntry
import com.ravi.lenspulse.ui.Host
import com.ravi.lenspulse.ui.Screen
import com.ravi.lenspulse.ui.ScreenData
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.kit.clickable
import com.ravi.lenspulse.ui.kit.margins
import com.ravi.lenspulse.ui.kit.weight
import com.ravi.lenspulse.ui.widget.ActivityChart
import com.ravi.lenspulse.ui.widget.DurationBar
import com.ravi.lenspulse.ui.widget.SegmentBar
import com.ravi.lenspulse.ui.widget.durationColor

/** Session at a glance: health, activity, journey, slow code, network, noisy tags. */
class InsightsScreen(private val host: Host) : Screen {
    private val ui = host.ui
    private val column = ui.column().apply { setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(20)) }
    private var lastBuild = 0L
    private var lastKey = ""

    override val view: View = ScrollView(ui.ctx).apply {
        isFillViewport = true
        addView(column)
    }

    private var latest: ScreenData? = null
    private val trailing = Runnable { latest?.let { lastBuild = 0; bind(it) } }

    /** At most one rebuild per second, but always a trailing one so the latest data is shown. */
    override fun bind(data: ScreenData) {
        latest = data
        val key = data.session.id + data.live
        val now = SystemClock.uptimeMillis()
        view.removeCallbacks(trailing)
        if (key == lastKey && now - lastBuild < 1_000) {
            view.postDelayed(trailing, 1_000 - (now - lastBuild))
            return
        }
        lastKey = key
        lastBuild = now
        build(data, InsightsEngine.compute(data.entries, data.session.startTime, data.now))
    }

    private fun gap(v: View, top: Int = 10) = column.addView(v, ui.lp(match = true).apply { topMargin = ui.dp(top) })

    private fun build(d: ScreenData, s: Insights) {
        column.removeAllViews()
        crashBanner(d, s)
        header(d, s)
        healthTiles(d, s)
        activity(d, s)
        journey(d, s)
        slowCode(d, s)
        network(s)
        tags(s)
    }

    private fun crashBanner(d: ScreenData, s: Insights) {
        val prev = host.rt.previousCrash
        val (overline, title, sub, action) = when {
            !d.live && s.lastCrash != null -> listOf("This session crashed", crashTitle(s.lastCrash),
                "after ${Format.duration(s.lastCrash.time - d.session.startTime)}", "Open crash")
            d.live && prev != null -> listOf("Last session crashed", prev.crashTitle ?: "Crash",
                "${Format.day(prev.startTime)} · ${Format.duration(prev.durationMs)}", "Open")
            else -> return
        }
        val card = ui.column(
            ui.text(overline, Ui.T.Overline, ui.error),
            ui.space(6),
            ui.text(title, Ui.T.Title, ui.text, lines = 2),
            ui.space(4),
            ui.row(Gravity.CENTER_VERTICAL,
                ui.text(sub, Ui.T.Sub).apply { weight(1f) },
                ui.text("$action  →", Ui.T.Sub, ui.error).apply { typeface = ui.medium }),
        ).apply {
            background = ui.rounded(ui.tint(ui.error, 0.08f), 14, ui.tint(ui.error, 0.35f))
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
        }
        card.clickable(ui, 14) {
            if (!d.live && s.lastCrash != null) host.openDetail(s.lastCrash)
            else if (prev != null) host.openSession(prev, focusCrash = true)
        }
        column.addView(card, ui.lp(match = true).apply { bottomMargin = ui.dp(4) })
    }

    private fun crashTitle(c: CrashEntry) =
        Format.simpleClass(c.rootCause.type) + (c.rootCause.message?.let { ": $it" } ?: "")

    private fun header(d: ScreenData, s: Insights) {
        val dur = ui.text(Format.duration(s.durationMs), Ui.T.Display)
        val label = ui.text(if (d.live) "session so far" else "session length", Ui.T.Caption)
        val meta = ui.text("${d.session.appVersion}  ·  ${d.session.device}  ·  ${d.session.os}", Ui.T.Caption, lines = 2)
        val taps = d.entries.count { it is com.ravi.lenspulse.model.TapEntry }
        val events = ui.column(
            ui.text("${s.journey.size} · $taps", Ui.T.Number).apply { gravity = Gravity.END },
            ui.text("screens · taps", Ui.T.Caption).apply { gravity = Gravity.END },
        )
        val top = ui.row(Gravity.BOTTOM, ui.column(dur, ui.space(4), label).apply { weight(1f) }, events)
        gap(ui.column(top, ui.space(10), meta), top = 8)
    }

    private fun healthTiles(d: ScreenData, s: Insights) {
        val h = s.health
        val row = ui.row(Gravity.CENTER_VERTICAL)
        fun tile(value: Int, label: String, color: Int, onTap: () -> Unit) {
            val active = value > 0
            val t = ui.column(
                ui.text(value.toString(), Ui.T.Number, if (active) color else ui.text3),
                ui.space(4),
                ui.text(label, Ui.T.Caption, if (active) ui.text2 else ui.text3),
            ).apply {
                background = ui.rounded(if (active) ui.tint(color, 0.07f) else ui.surface, 12,
                    if (active) ui.tint(color, 0.30f) else ui.line)
                setPadding(ui.dp(12), ui.dp(12), ui.dp(8), ui.dp(12))
            }
            if (active) t.clickable(ui, 12, onTap)
            row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (row.childCount > 0) leftMargin = ui.dp(8)
            })
        }
        tile(h.crashes, "Crashes", ui.error) { host.showTimeline(TimelineFilter(kinds = setOf(Kind.CRASH), windowLabel = "Crashes")) }
        tile(h.anrs, "ANRs", ui.warn) { host.showTimeline(TimelineFilter(kinds = setOf(Kind.ANR), windowLabel = "ANRs and freezes")) }
        tile(h.errors, "Error logs", ui.error) { host.showTimeline(TimelineFilter(lens = Lens.LOGS, minLevel = 6)) }
        tile(h.httpFailures, "HTTP fails", ui.warn) {
            host.showTimeline(TimelineFilter(kinds = setOf(Kind.NETWORK), windowLabel = "Network", query = ""))
        }
        gap(row, top = 16)
    }

    private fun activity(d: ScreenData, s: Insights) {
        val a = s.activity
        val card = ui.card("Activity")
        val chart = ActivityChart(ui.ctx, ui).apply {
            set(a)
            onBarTap = { i ->
                val from = a.start + i * a.bucketMs
                host.showTimeline(TimelineFilter(window = from..(from + a.bucketMs),
                    windowLabel = "${Format.offset(from - d.session.startTime)} → ${Format.offset(from + a.bucketMs - d.session.startTime)}"))
            }
        }
        card.addView(chart, ui.lp(match = true))
        val legend = ui.row(Gravity.CENTER_VERTICAL,
            ui.text("each bar ${Format.duration(a.bucketMs)} · peak ${a.peak} · tap a bar", Ui.T.Caption).apply { weight(1f) },
            dot(ui.error), ui.text("error", Ui.T.Caption).margins(ui, l = 4, r = 10),
            dot(ui.warn), ui.text("warn", Ui.T.Caption).margins(ui, l = 4),
        )
        card.addView(legend, ui.lp(match = true).apply { topMargin = ui.dp(10) })
        gap(card)
    }

    private fun dot(c: Int) = View(ui.ctx).apply {
        background = ui.rounded(c, 4)
        layoutParams = LinearLayout.LayoutParams(ui.dp(8), ui.dp(8))
    }

    private fun journey(d: ScreenData, s: Insights) {
        val card = ui.card("User journey")
        if (s.journey.isEmpty()) {
            card.addView(ui.text("No screens yet.", Ui.T.Sub, ui.text3))
            gap(card)
            return
        }
        val strip = ui.row(Gravity.CENTER_VERTICAL)
        var stageIdx = 0
        s.journey.forEachIndexed { i, step ->
            // Stages that happened before this step's end are shown inline, in order.
            while (stageIdx < s.stages.size && s.stages[stageIdx].time <= step.enteredAt + step.dwellMs) {
                if (s.stages[stageIdx].time >= step.enteredAt || i == 0) {
                    strip.addView(ui.pill("◆ ${s.stages[stageIdx].name}", ui.accent).margins(ui, r = 6))
                }
                stageIdx++
            }
            val c = when {
                step.crashedHere -> ui.error
                step.issues > 0 -> ui.warn
                else -> ui.text
            }
            // Explicit WRAP widths: inside a horizontal scroll a vertical LinearLayout's
            // default MATCH_PARENT children would collapse to zero width.
            val box = ui.column(
                ui.text(step.screen, Ui.T.Body, c).apply { typeface = ui.medium; layoutParams = ui.lp() },
                ui.space(3),
                ui.text(
                    (if (step.crashedHere) "✕ crashed · " else "") + Format.duration(step.dwellMs) +
                        if (step.issues > 0 && !step.crashedHere) " · ${step.issues} errors" else "",
                    Ui.T.Caption, if (step.crashedHere) ui.error else ui.text3).apply { layoutParams = ui.lp() },
            ).apply {
                background = ui.rounded(if (step.crashedHere) ui.tint(ui.error, 0.07f) else ui.surface2, 10,
                    if (step.crashedHere) ui.tint(ui.error, 0.35f) else null)
                setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9))
            }
            box.clickable(ui, 10) {
                host.showTimeline(TimelineFilter(window = step.enteredAt..(step.enteredAt + step.dwellMs),
                    windowLabel = "On ${step.screen} · ${Format.duration(step.dwellMs)}"))
            }
            if (i > 0) strip.addView(ui.text("→", Ui.T.Sub, ui.text3).margins(ui, l = 6, r = 6))
            strip.addView(box)
        }
        val scroll = HorizontalScrollView(ui.ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
            post { fullScroll(View.FOCUS_RIGHT) }
        }
        card.addView(scroll, ui.lp(match = true))
        card.addView(ui.text("${s.journey.size} screens · tap one to see what happened there", Ui.T.Caption),
            ui.lp(match = true).apply { topMargin = ui.dp(10) })
        gap(card)
    }

    private fun slowCode(d: ScreenData, s: Insights) {
        val card = ui.card("Slowest on main thread")
        val hasTraces = d.entries.any { it is TraceEntry }
        if (s.slowCalls.isNotEmpty()) {
            val max = s.slowCalls.maxOf { it.durMs }
            s.slowCalls.forEach { c ->
                val name = ui.text(c.name + if (c.count > 1) "  ×${c.count}" else "", Ui.T.Mono, lines = 1).apply { weight(1f) }
                val ms = ui.text(String.format(java.util.Locale.US, "%.1fms", c.durMs), Ui.T.Mono, ui.durationColor(c.durMs))
                val bar = DurationBar(ui.ctx, ui).apply { set((c.durMs / max).toFloat(), ui.durationColor(c.durMs)) }
                val item = ui.column(ui.row(Gravity.CENTER_VERTICAL, name, ms), ui.space(6), bar).apply {
                    setPadding(0, ui.dp(6), 0, ui.dp(6))
                }
                item.clickable(ui, 8) {
                    d.entries.firstOrNull { it.id == c.entryId && it is TraceEntry }?.let(host::openDetail)
                }
                card.addView(item, ui.lp(match = true))
            }
            card.addView(ui.text("average per call · amber ≥16ms (dropped frame) · red ≥100ms", Ui.T.Caption),
                ui.lp(match = true).apply { topMargin = ui.dp(6) })
        } else if (s.slowLifecycle.isNotEmpty()) {
            s.slowLifecycle.forEach { l ->
                card.addView(ui.row(Gravity.CENTER_VERTICAL,
                    ui.text("${l.component}.${l.event}", Ui.T.Mono, lines = 1).apply { weight(1f) },
                    ui.text("${l.durationMs}ms", Ui.T.Mono, ui.durationColor(l.durationMs.toDouble()))),
                    ui.lp(match = true).apply { bottomMargin = ui.dp(8) })
            }
        } else {
            card.addView(ui.text(
                if (hasTraces) "Nothing slow. Every traced call finished under 4ms."
                else "Apply the Gradle plugin  id(\"com.ravi.lenspulse\")  to see which of your functions ran and how long each took.",
                Ui.T.Sub, ui.text3))
        }
        gap(card)
    }

    private fun network(s: Insights) {
        val n = s.network
        val card = ui.card("Network", if (n.count > 0) "All calls" else null) {
            host.showTimeline(TimelineFilter(lens = Lens.NETWORK))
        }
        if (n.count == 0) {
            card.addView(ui.text("No HTTP calls. Add LensPulseInterceptor() to your OkHttpClient.", Ui.T.Sub, ui.text3))
            gap(card)
            return
        }
        val stats = ui.row(Gravity.TOP)
        fun stat(v: String, l: String, c: Int = ui.text) = stats.addView(
            ui.column(ui.text(v, Ui.T.Title, c), ui.space(3), ui.text(l, Ui.T.Caption)),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stat(n.count.toString(), "calls")
        stat(n.failures.toString(), "failed", if (n.failures > 0) ui.error else ui.text3)
        stat(Format.duration(n.p50), "median")
        stat(Format.duration(n.p95), "p95", if (n.p95 >= 1_000) ui.warn else ui.text)
        card.addView(stats, ui.lp(match = true))
        val colors = intArrayOf(ui.ok, ui.color(com.ravi.lenspulse.R.color.lp_info), ui.warn, ui.error, ui.tint(ui.error, 0.55f))
        card.addView(SegmentBar(ui.ctx, ui).apply { set(n.statusBuckets, colors) },
            ui.lp(match = true).apply { topMargin = ui.dp(14) })
        val legend = ui.row(Gravity.CENTER_VERTICAL)
        listOf("2xx", "3xx", "4xx", "5xx", "failed").forEachIndexed { i, l ->
            if (n.statusBuckets[i] == 0) return@forEachIndexed
            legend.addView(dot(colors[i]))
            legend.addView(ui.text("$l ${n.statusBuckets[i]}", Ui.T.Caption).margins(ui, l = 4, r = 12))
        }
        card.addView(legend, ui.lp(match = true).apply { topMargin = ui.dp(8) })
        n.slowest?.let { sl ->
            val row = ui.row(Gravity.CENTER_VERTICAL,
                ui.text("slowest", Ui.T.Caption).margins(ui, r = 8),
                ui.text("${sl.method} ${sl.path}", Ui.T.MonoSub, lines = 1).apply { weight(1f) },
                ui.text(Format.duration(sl.durationMs), Ui.T.MonoSub, ui.durationColor(sl.durationMs / 4.0)))
            row.setPadding(0, ui.dp(8), 0, ui.dp(2))
            row.clickable(ui, 8) { host.openDetail(sl) }
            card.addView(row, ui.lp(match = true).apply { topMargin = ui.dp(6) })
        }
        gap(card)
    }

    private fun tags(s: Insights) {
        if (s.topTags.isEmpty()) return
        val card = ui.card("Noisiest log tags")
        val max = s.topTags.maxOf { it.count }.coerceAtLeast(1)
        s.topTags.forEach { t ->
            val head = ui.row(Gravity.CENTER_VERTICAL,
                ui.text(t.tag, Ui.T.Mono, lines = 1).apply { weight(1f) },
                ui.text(if (t.errors > 0) "${t.errors} E  " else "", Ui.T.MonoSub, ui.error),
                ui.text(Format.count(t.count), Ui.T.MonoSub))
            val bar = DurationBar(ui.ctx, ui, 3).apply {
                set(t.count.toFloat() / max, if (t.errors > 0) ui.tint(ui.error, 0.7f) else ui.tint(ui.text2, 0.45f))
            }
            val item = ui.column(head, ui.space(5), bar).apply { setPadding(0, ui.dp(6), 0, ui.dp(6)) }
            item.clickable(ui, 8) { host.showTimeline(TimelineFilter(lens = Lens.LOGS, query = "tag:${t.tag}")) }
            card.addView(item, ui.lp(match = true))
        }
        gap(card)
    }
}
