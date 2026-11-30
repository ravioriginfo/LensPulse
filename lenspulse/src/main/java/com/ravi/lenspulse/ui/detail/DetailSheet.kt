package com.ravi.lenspulse.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.NestedScrollView
import com.ravi.lenspulse.insights.FlowBuilder
import com.ravi.lenspulse.insights.InsightsEngine
import com.ravi.lenspulse.insights.StackFrames
import com.ravi.lenspulse.model.AnrEntry
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.EventEntry
import com.ravi.lenspulse.model.ExitEntry
import com.ravi.lenspulse.model.LifecycleEntry
import com.ravi.lenspulse.model.LogEntry
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.model.TapEntry
import com.ravi.lenspulse.model.ThrowableInfo
import com.ravi.lenspulse.model.TraceEntry
import com.ravi.lenspulse.ui.Host
import com.ravi.lenspulse.ui.kit.Describe
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.kit.clickable
import com.ravi.lenspulse.ui.kit.weight
import com.ravi.lenspulse.ui.screens.EntryRow
import com.ravi.lenspulse.ui.screens.TimelineFilter
import com.ravi.lenspulse.ui.widget.durationColor
import org.json.JSONArray
import org.json.JSONObject

/** Everything about one entry. Same skeleton for every kind: header, actions, sections. */
object DetailSheet {

    /**
     * A detail page shown inside the panel (on top of the current tab), so everything stays in
     * one view: `←  [BADGE]  11:07:56.123 · +12.3s · main`, actions, then the body.
     */
    fun build(host: Host, e: PulseEntry, onBack: () -> Unit): View {
        val ui = host.ui
        val activity = ui.ctx
        val d = host.data
        val body = ui.column().apply { setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(32)) }
        val b = Builder(ui, body, d.appPackages)

        // Header
        val c = ui.railColor(e)
        val header = ui.row(Gravity.CENTER_VERTICAL,
            ui.icon(com.ravi.lenspulse.R.drawable.lp_ic_back, ui.text, 20) { onBack() },
            ui.pill(Describe.badge(e), c),
            ui.text("${Format.clock(e.time)}  ·  ${Format.offset(e.time - d.session.startTime)}  ·  ${e.thread}",
                Ui.T.Caption, ui.color(com.ravi.lenspulse.R.color.lp_time), lines = 1).apply { setPadding(ui.dp(8), 0, 0, 0); weight(1f) },
        ).apply { setPadding(ui.dp(4), ui.dp(2), ui.dp(12), ui.dp(2)) }

        // Actions: copy is always there, in the same place.
        val actions = ui.row(Gravity.CENTER_VERTICAL)
        fun action(label: String, onClick: () -> Unit) = actions.addView(ui.text(label, Ui.T.Sub, ui.accent).apply {
            typeface = ui.medium
            background = ui.rounded(ui.tint(ui.accent, 0.10f), 16)
            setPadding(ui.dp(14), ui.dp(7), ui.dp(14), ui.dp(7))
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = ui.dp(8) })
        action("Copy") { copy(activity, Describe.full(e)) }
        action("Around this") {
            host.showTimeline(TimelineFilter(window = (e.time - 3_000)..(e.time + 3_000),
                windowLabel = "±3s around ${Format.offset(e.time - d.session.startTime)}"))
        }

        when (e) {
            is CrashEntry -> b.crash(e, d.entries, host)
            is AnrEntry -> b.anr(e, d.entries, host)
            is NetworkEntry -> b.network(e)
            is LogEntry -> b.log(e)
            is TapEntry -> b.tap(e, d.entries)
            is TraceEntry -> b.trace(e)
            is ScreenEntry -> b.kv(e.name, listOf("type" to if (e.isFragment) "Fragment" else "Activity", "host" to e.host))
            is LifecycleEntry -> b.kv("${e.component}.${e.event}", listOf("duration" to e.durationMs.takeIf { it >= 0 }?.let { "${it}ms" }))
            is StageEntry -> b.kv(e.name, listOf("marked at" to Format.clock(e.time)))
            is EventEntry -> b.kv(e.name, e.props.map { it.key to it.value })
            is ExitEntry -> b.kv("Previous run: ${e.reason}", listOf("when" to Format.day(e.exitTime), "details" to e.description))
        }
        body.addView(actions, 0, ui.lp(match = true).apply { topMargin = ui.dp(4) })

        return ui.column(header, ui.divider()).apply {
            setBackgroundColor(ui.bg)
            isClickable = true // swallow touches meant for the tab underneath
            addView(NestedScrollView(activity).apply { addView(body) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun copy(ctx: Context, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("LensPulse", text))
        Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
    }

    private class Builder(val ui: Ui, val body: LinearLayout, val pkgs: List<String>) {

        fun title(s: String, color: Int = ui.text) =
            body.addView(ui.text(s, Ui.T.Title, color).apply { setTextIsSelectable(true) },
                ui.lp(match = true).apply { topMargin = ui.dp(12) })

        fun line(s: String, t: Ui.T = Ui.T.Body, color: Int? = null, top: Int = 6) =
            body.addView(ui.text(s, t, color).apply { setTextIsSelectable(true) },
                ui.lp(match = true).apply { topMargin = ui.dp(top) })

        fun section(s: String) = body.addView(ui.text(s, Ui.T.Overline),
            ui.lp(match = true).apply { topMargin = ui.dp(24); bottomMargin = ui.dp(8) })

        fun kv(title: String, pairs: List<Pair<String, String?>>) {
            title(title)
            table(pairs)
        }

        fun table(pairs: List<Pair<String, String?>>) {
            val box = ui.column().apply {
                background = ui.rounded(ui.surface2, 10)
                setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
            }
            pairs.filter { it.second != null }.forEach { (k, v) ->
                box.addView(ui.row(Gravity.TOP,
                    ui.text(k, Ui.T.Caption).apply { layoutParams = LinearLayout.LayoutParams(ui.dp(92), ViewGroup.LayoutParams.WRAP_CONTENT) },
                    ui.text(v, Ui.T.MonoSub, ui.text).apply { setTextIsSelectable(true); weight(1f) },
                ).apply { setPadding(0, ui.dp(5), 0, ui.dp(5)) }, ui.lp(match = true))
            }
            if (box.childCount > 0) body.addView(box, ui.lp(match = true).apply { topMargin = ui.dp(12) })
        }

        /** Monospace block that scrolls horizontally instead of wrapping (keeps JSON/stack shape). */
        fun code(s: String, color: Int = ui.text) {
            val tv = ui.text(s, Ui.T.Mono, color).apply {
                setTextIsSelectable(true)
                setHorizontallyScrolling(true)
            }
            body.addView(HorizontalScrollView(ui.ctx).apply {
                addView(tv)
                background = ui.rounded(ui.codeBg, 10, ui.codeLine)
                setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            }, ui.lp(match = true))
        }

        // ---- kinds -------------------------------------------------------------------------

        fun crash(e: CrashEntry, all: List<PulseEntry>, act: Host) {
            val root = e.rootCause
            title(Format.simpleClass(root.type), ui.error)
            root.message?.let { line(it) }
            (StackFrames.firstAppFrame(root.frames, pkgs) ?: StackFrames.firstAppFrame(e.error.frames, pkgs))?.let {
                line("at " + StackFrames.short(it), Ui.T.Mono, ui.accent, top = 8)
            }
            section(if (e.causes.isEmpty()) "Stack trace" else "Root cause stack")
            stack(root.frames)
            breadcrumbs(e, all, act)
            val others = listOf(e.error) + e.causes.dropLast(1)
            if (e.causes.isNotEmpty()) others.forEach { t -> throwableSection(t, if (t === e.error) "Thrown" else "Caused by") }
        }

        fun anr(e: AnrEntry, all: List<PulseEntry>, act: Host) {
            title(if (e.severe) "App not responding" else "Main thread froze", if (e.severe) ui.error else ui.warn)
            line("Main thread was blocked for ${Format.duration(e.blockedMs)}. This is where it was stuck:", Ui.T.Sub)
            section("Main thread")
            stack(e.mainStack)
            breadcrumbs(e, all, act)
        }

        private fun throwableSection(t: ThrowableInfo, label: String) {
            section(label)
            line(t.type + (t.message?.let { ": $it" } ?: ""), Ui.T.MonoSub, top = 0)
            body.addView(ui.space(8))
            stack(t.frames)
        }

        /** Your frames in full colour with an accent bar; framework runs folded, tap to unfold. */
        fun stack(frames: List<String>) {
            val box = ui.column().apply {
                background = ui.rounded(ui.codeBg, 10, ui.codeLine)
                setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
            }
            StackFrames.group(frames, pkgs).forEach { item ->
                when (item) {
                    is StackFrames.Item.App -> box.addView(frameRow(item.frame, true))
                    is StackFrames.Item.Framework -> box.addView(frameRow(item.frame, false))
                    is StackFrames.Item.Folded -> {
                        val holder = ui.column()
                        val fold = ui.text("+ ${item.frames.size} framework frames", Ui.T.Caption, ui.text3).apply {
                            setPadding(ui.dp(10), ui.dp(5), 0, ui.dp(5))
                        }
                        fold.setOnClickListener {
                            holder.removeAllViews()
                            item.frames.forEach { holder.addView(frameRow(it, false)) }
                        }
                        holder.addView(fold)
                        box.addView(holder)
                    }
                }
            }
            body.addView(box, ui.lp(match = true))
        }

        private fun frameRow(frame: String, app: Boolean): View {
            val t = ui.text(if (app) StackFrames.short(frame) else frame.substringBefore('('), Ui.T.MonoSub,
                if (app) ui.text else ui.text3, lines = 2)
            if (app) t.typeface = android.graphics.Typeface.create(ui.mono, android.graphics.Typeface.BOLD)
            val rail = View(ui.ctx).apply { background = ui.rounded(if (app) ui.accent else 0, 2) }
            return ui.row(Gravity.CENTER_VERTICAL).apply {
                addView(rail, LinearLayout.LayoutParams(ui.dp(3), ui.dp(16)))
                addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = ui.dp(7) })
                setPadding(0, ui.dp(3), 0, ui.dp(3))
                setOnLongClickListener {
                    copy(ui.ctx, frame); true
                }
            }
        }

        private fun breadcrumbs(target: PulseEntry, all: List<PulseEntry>, act: Host) {
            val crumbs = InsightsEngine.breadcrumbs(all, target)
            if (crumbs.isEmpty()) return
            section("What happened before")
            val box = ui.column().apply { background = ui.rounded(ui.surface, 10, ui.line) }
            val start = act.data.session.startTime
            crumbs.forEach { c ->
                box.addView(EntryRow(ui, dense = true).apply {
                    bind(c, start, pkgs)
                    clickable(ui, 0) { act.openDetail(c) }
                })
            }
            body.addView(box, ui.lp(match = true))
        }

        fun network(e: NetworkEntry) {
            val c = ui.railColor(e)
            title("${e.method}  ${if (e.code > 0) e.code.toString() else "failed"}", c)
            line(e.url, Ui.T.MonoSub, ui.text2)
            table(listOf(
                "duration" to Format.duration(e.durationMs),
                "request" to Format.bytes(e.requestBytes).takeIf { e.requestBytes >= 0 },
                "response" to Format.bytes(e.responseBytes).takeIf { e.responseBytes >= 0 },
                "type" to e.contentType,
                "error" to e.error,
            ))
            section("Request")
            headers(e.requestHeaders)
            e.requestBody?.takeIf { it.isNotEmpty() }?.let { body.addView(ui.space(8)); code(pretty(it)) }
            section("Response")
            headers(e.responseHeaders)
            e.responseBody?.takeIf { it.isNotEmpty() }?.let { body.addView(ui.space(8)); code(pretty(it)) }
        }

        private fun headers(h: Map<String, String>) {
            if (h.isEmpty()) {
                line("no headers", Ui.T.Caption, top = 0)
                return
            }
            code(h.entries.joinToString("\n") { "${it.key}: ${it.value}" }, ui.text2)
        }

        private fun pretty(s: String): String = runCatching {
            val t = s.trim()
            when {
                t.startsWith("{") -> JSONObject(t).toString(2)
                t.startsWith("[") -> JSONArray(t).toString(2)
                else -> s
            }
        }.getOrDefault(s)

        fun log(e: LogEntry) {
            title(e.tag, ui.severityColor(e.severity))
            body.addView(ui.space(10))
            code(e.message)
        }

        fun tap(e: TapEntry, all: List<PulseEntry>) {
            title(e.title)
            table(listOf(
                "screen" to e.screen,
                "view" to e.viewClass,
                "id" to e.viewId?.let { "R.id.$it" },
                "label" to e.label,
                "handler" to e.handler,
                "position" to "${e.x}, ${e.y}",
            ))
            val next = all.firstOrNull { it is TapEntry && it.time > e.time }?.time ?: Long.MAX_VALUE
            val triggered = all.filterIsInstance<TraceEntry>().filter {
                it.mainThread && it.time - e.time in 0..FlowBuilder.TAP_WINDOW_MS && it.time < next
            }
            section("Code it triggered")
            if (triggered.isEmpty()) {
                line("No traced code ran. Apply the LensPulse Gradle plugin to see the functions behind this tap.", Ui.T.Sub, ui.text3, top = 0)
            } else {
                val box = ui.column().apply { background = ui.rounded(ui.surface2, 10); setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8)) }
                triggered.forEach { tree(box, it.root, 0, it.root.durUs, true) }
                body.addView(box, ui.lp(match = true))
            }
        }

        fun trace(e: TraceEntry) {
            title(e.root.name)
            line("${Format.durationUs(e.root.durUs)}" + (if (e.root.count > 1) " over ${e.root.count} calls" else "") +
                " · ${if (e.mainThread) "main thread" else e.thread}", Ui.T.Sub)
            com.ravi.lenspulse.code.CodeIndex.find(e.root.name)?.let { snippet ->
                section("Code walk")
                body.addView(com.ravi.lenspulse.ui.widget.CodeGlimpse(ui).apply {
                    show(snippet, e.root, walk = true, mainThread = e.mainThread)
                }, ui.lp(match = true))
            }
            section("Call tree")
            val box = ui.column().apply { background = ui.rounded(ui.surface2, 10); setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8)) }
            tree(box, e.root, 0, e.root.durUs, e.mainThread)
            body.addView(box, ui.lp(match = true))
        }

        private fun tree(box: LinearLayout, n: CallNode, depth: Int, rootUs: Long, main: Boolean) {
            val ms = n.durUs / 1000.0
            val name: TextView = ui.text(n.name + if (n.count > 1) "  ×${n.count}" else "", Ui.T.MonoSub,
                if (depth == 0) ui.text else ui.text2, lines = 1)
            val dur = ui.text(Format.durationUs(n.durUs), Ui.T.MonoSub, ui.durationColor(ms / n.count, main))
            box.addView(ui.row(Gravity.CENTER_VERTICAL, name.apply { weight(1f) }, dur).apply {
                setPadding(ui.dp(12) * depth, ui.dp(3), 0, ui.dp(3))
            }, ui.lp(match = true))
            n.children.forEach { tree(box, it, depth + 1, rootUs, main) }
            if (n.dropped > 0) {
                box.addView(ui.text("… ${n.dropped} more calls", Ui.T.Caption).apply {
                    setPadding(ui.dp(12) * (depth + 1), ui.dp(2), 0, ui.dp(2))
                })
            }
        }
    }
}
