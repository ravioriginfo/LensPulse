package com.ravi.lenspulse.ui.screens

import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ravi.lenspulse.R
import com.ravi.lenspulse.model.AnrEntry
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.EventEntry
import com.ravi.lenspulse.model.ExitEntry
import com.ravi.lenspulse.model.Kind
import com.ravi.lenspulse.model.LifecycleEntry
import com.ravi.lenspulse.model.LogEntry
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.model.Severity
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.model.TapEntry
import com.ravi.lenspulse.model.TraceEntry
import com.ravi.lenspulse.ui.Host
import com.ravi.lenspulse.ui.Screen
import com.ravi.lenspulse.ui.ScreenData
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.kit.weight

enum class Lens(val label: String) {
    ALL("All"), LOGS("Logs"), TAPS("Taps"), SCREENS("Screens"), NETWORK("Network"), CODE("Code"), ISSUES("Issues");

    fun accepts(e: PulseEntry): Boolean = when (this) {
        ALL -> e !is TraceEntry
        LOGS -> e is LogEntry
        TAPS -> e is TapEntry
        SCREENS -> e is ScreenEntry || e is LifecycleEntry
        NETWORK -> e is NetworkEntry
        CODE -> e is TraceEntry
        ISSUES -> e.severity >= Severity.WARN || e is CrashEntry || e is AnrEntry || e is ExitEntry
    }
}

data class TimelineFilter(
    val lens: Lens = Lens.ALL,
    val minLevel: Int = 2,
    val query: String = "",
    /** Restrict to a time window (from a chart bar, a journey step or a Flow call). */
    val window: LongRange? = null,
    val windowLabel: String? = null,
    val kinds: Set<Kind>? = null,
) {
    fun accepts(e: PulseEntry): Boolean {
        if (window != null && e.time !in window) return false
        if (kinds != null && e.kind !in kinds && e !is StageEntry) return false
        if (kinds == null && !lens.accepts(e) && e !is StageEntry) return false
        if (e is LogEntry && e.level < minLevel) return false
        if (query.isNotBlank() && !matches(e, query)) return false
        return true
    }

    /** `term`, `!term` (exclude), `tag:Name`, several separated by spaces (all must match). */
    private fun matches(e: PulseEntry, q: String): Boolean = q.trim().split(Regex("\\s+")).all { raw ->
        val neg = raw.startsWith("!")
        val term = raw.removePrefix("!")
        val hit = if (term.startsWith("tag:")) {
            e is LogEntry && e.tag.contains(term.removePrefix("tag:"), ignoreCase = true)
        } else haystack(e).contains(term, ignoreCase = true)
        hit != neg
    }

    private fun haystack(e: PulseEntry): String = when (e) {
        is LogEntry -> e.tag + " " + e.message
        is NetworkEntry -> e.method + " " + e.url + " " + e.code + " " + (e.error ?: "")
        is TapEntry -> listOfNotNull(e.screen, e.label, e.viewId, e.viewClass, e.handler).joinToString(" ")
        is ScreenEntry -> e.name + " " + (e.host ?: "")
        is LifecycleEntry -> e.component + " " + e.event
        is CrashEntry -> e.error.type + " " + e.error.message + " " + e.causes.joinToString { it.type + " " + it.message }
        is EventEntry -> e.name + " " + e.props
        is StageEntry -> e.name
        is TraceEntry -> e.root.selfAndDescendants().joinToString(" ") { it.name }
        is AnrEntry -> "anr freeze " + e.mainStack.take(5).joinToString(" ")
        is ExitEntry -> e.reason + " " + (e.description ?: "")
    }
}

/** Unified chronological list, newest at the bottom (like logcat). */
class TimelineScreen(private val host: Host) : Screen {
    private val ui = host.ui
    private var filter = TimelineFilter()
    private var paused = false
    private var stickToBottom = true
    private var lastData: ScreenData? = null
    private var shown: List<PulseEntry> = emptyList()

    private val adapter = Adapter()
    private val list = RecyclerView(ui.ctx)
    private val layout = LinearLayoutManager(ui.ctx).apply { stackFromEnd = true }
    private val chips = LinearLayout(ui.ctx)
    private val levels = LinearLayout(ui.ctx)
    private val windowBar = ui.row(Gravity.CENTER_VERTICAL)
    private val windowText = ui.text("", Ui.T.Sub, ui.accent, lines = 1)
    private val stageSticky = EntryRow.stageHeader(ui).apply {
        setBackgroundColor(ui.bg)
        visibility = View.GONE
    }
    private val newPill = ui.pill("", ui.surface, filled = true)
    private val pauseBtn = ui.icon(R.drawable.lp_ic_pause, ui.text2, 18) { togglePause() }
    private val emptyView = ui.empty("Nothing here yet", "Use the app — logs, taps, screens and calls appear live.")
    private val search: EditText = EditText(ui.ctx).apply {
        hint = "Search  (!skip  tag:X)"
        textSize = 13.5f
        setTextColor(ui.text)
        setHintTextColor(ui.text3)
        background = null
        isSingleLine = true
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filter = filter.copy(query = s?.toString().orEmpty())
                apply()
            }
        })
    }

    override val view: View = buildView()

    private fun buildView(): View {
        val root = LinearLayout(ui.ctx).apply { orientation = LinearLayout.VERTICAL }

        val searchBox = ui.row(Gravity.CENTER_VERTICAL,
            ui.icon(R.drawable.lp_ic_search, ui.text3, 18).apply { setPadding(ui.dp(10), 0, ui.dp(2), 0) },
            search.apply { weight(1f) },
            levels,
        ).apply { background = ui.rounded(ui.surface, 12, ui.line) }
        val top = ui.row(Gravity.CENTER_VERTICAL, searchBox.apply { weight(1f) }, pauseBtn)
        top.setPadding(ui.dp(12), ui.dp(10), ui.dp(4), ui.dp(4))
        root.addView(top, ui.lp(match = true))

        chips.orientation = LinearLayout.HORIZONTAL
        chips.setPadding(ui.dp(12), ui.dp(4), ui.dp(12), ui.dp(8))
        root.addView(HorizontalScrollView(ui.ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        }, ui.lp(match = true))

        windowBar.apply {
            setPadding(ui.dp(16), ui.dp(6), ui.dp(4), ui.dp(6))
            setBackgroundColor(ui.tint(ui.accent, 0.08f))
            addView(windowText.apply { weight(1f) })
            addView(ui.icon(R.drawable.lp_ic_close, ui.accent, 16) {
                filter = filter.copy(window = null, windowLabel = null, kinds = null); renderChips(); apply()
            })
            visibility = View.GONE
        }
        root.addView(windowBar, ui.lp(match = true))
        root.addView(ui.divider())

        list.layoutManager = layout
        list.adapter = adapter
        list.itemAnimator = null
        list.clipToPadding = false
        list.setPadding(0, 0, 0, ui.dp(12))
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                stickToBottom = !rv.canScrollVertically(1)
                if (stickToBottom) newPill.visibility = View.GONE
                updateSticky()
            }
        })
        val frame = FrameLayout(ui.ctx)
        frame.addView(list, ui.frameMatch())
        frame.addView(emptyView, ui.frameMatch())
        frame.addView(stageSticky, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        newPill.apply {
            textSize = 12f
            setPadding(ui.dp(14), ui.dp(7), ui.dp(14), ui.dp(7))
            background = ui.rounded(ui.accent, 18)
            visibility = View.GONE
            setOnClickListener { scrollToBottom() }
        }
        frame.addView(newPill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = ui.dp(16) })
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        renderChips()
        renderLevels()
        return root
    }

    fun setFilter(f: TimelineFilter) {
        filter = f.copy(query = filter.query.takeIf { f.query.isEmpty() } ?: f.query)
        if (search.text.toString() != filter.query) search.setText(filter.query)
        renderChips()
        renderLevels()
        stickToBottom = f.window == null
        apply()
        if (f.window != null) list.post { list.scrollToPosition(0) }
    }

    override fun bind(data: ScreenData) {
        val first = lastData == null || lastData?.session?.id != data.session.id
        lastData = data
        if (paused && !first) return
        apply()
    }

    private fun togglePause() {
        paused = !paused
        pauseBtn.let { (it as android.widget.ImageView).setImageResource(if (paused) R.drawable.lp_ic_play else R.drawable.lp_ic_pause) }
        if (!paused) apply()
    }

    private fun apply() {
        val d = lastData ?: return
        val before = shown.size
        shown = d.entries.filter(filter::accepts)
        adapter.submitList(shown) {
            if (stickToBottom && filter.window == null) {
                scrollToBottom()
            } else if (shown.size > before && d.live) {
                newPill.text = "↓  ${shown.size - before} new"
                newPill.visibility = View.VISIBLE
            }
            updateSticky()
        }
        emptyView.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        windowBar.visibility = if (filter.window != null || filter.kinds != null) View.VISIBLE else View.GONE
        windowText.text = filter.windowLabel ?: filter.window?.let {
            "${Format.offset(it.first - d.session.startTime)} → ${Format.offset(it.last - d.session.startTime)}"
        } ?: "Filtered"
    }

    private fun scrollToBottom() {
        if (adapter.itemCount > 0) list.scrollToPosition(adapter.itemCount - 1)
        newPill.visibility = View.GONE
        stickToBottom = true
    }

    private fun updateSticky() {
        val pos = layout.findFirstVisibleItemPosition()
        if (pos == RecyclerView.NO_POSITION || pos >= shown.size) {
            stageSticky.visibility = View.GONE
            return
        }
        val stage = (pos downTo 0).asSequence().map { shown[it] }.firstOrNull { it is StageEntry } as StageEntry?
        val firstIsStage = shown[pos] is StageEntry
        if (stage == null || firstIsStage) {
            stageSticky.visibility = View.GONE
        } else {
            stageSticky.text = EntryRow.stageText(stage, lastData?.session?.startTime ?: 0)
            stageSticky.visibility = View.VISIBLE
        }
    }

    private fun renderChips() {
        chips.removeAllViews()
        Lens.entries.forEach { lens ->
            val on = filter.kinds == null && filter.lens == lens
            val chip = ui.text(lens.label, Ui.T.Sub, if (on) ui.surface else ui.text2).apply {
                typeface = ui.medium
                background = if (on) ui.rounded(ui.text, 16) else ui.rounded(ui.surface, 16, ui.line)
                setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
                setOnClickListener {
                    filter = filter.copy(lens = lens, kinds = null)
                    renderChips()
                    stickToBottom = filter.window == null
                    apply()
                }
            }
            chips.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = ui.dp(6)
            })
        }
    }

    /** V D I W E — minimum log level, one tap. */
    private fun renderLevels() {
        levels.removeAllViews()
        levels.setPadding(0, 0, ui.dp(6), 0)
        listOf(2 to "V", 3 to "D", 4 to "I", 5 to "W", 6 to "E").forEach { (lvl, s) ->
            val on = filter.minLevel == lvl
            val c = ui.severityColor(LogEntry(0, 0, "", lvl, "", "").severity)
            val t = ui.text(s, Ui.T.Caption, if (on) ui.surface else c).apply {
                typeface = ui.mono
                gravity = Gravity.CENTER
                background = if (on) ui.rounded(c, 6) else null
                setOnClickListener {
                    filter = filter.copy(minLevel = lvl)
                    renderLevels()
                    apply()
                }
            }
            levels.addView(t, LinearLayout.LayoutParams(ui.dp(20), ui.dp(22)).apply { leftMargin = ui.dp(1) })
        }
    }

    private inner class Adapter : ListAdapter<PulseEntry, RecyclerView.ViewHolder>(DIFF) {
        override fun getItemViewType(position: Int) = if (getItem(position) is StageEntry) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            if (viewType == 1) object : RecyclerView.ViewHolder(EntryRow.stageHeader(ui)) {}
            else object : RecyclerView.ViewHolder(EntryRow(ui).apply {
                background = ui.ripple(null, 0)
            }) {}

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val e = getItem(position)
            val d = lastData ?: return
            val v = holder.itemView
            if (v is EntryRow) {
                v.bind(e, d.session.startTime, d.appPackages)
                v.setOnClickListener { host.openDetail(e) }
            } else if (v is TextView && e is StageEntry) {
                v.text = EntryRow.stageText(e, d.session.startTime)
                v.setOnClickListener(null)
            }
        }
    }

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<PulseEntry>() {
            override fun areItemsTheSame(a: PulseEntry, b: PulseEntry) = a.id == b.id && a.kind == b.kind
            override fun areContentsTheSame(a: PulseEntry, b: PulseEntry) = a.id == b.id && a.kind == b.kind && a.time == b.time
        }
    }
}
