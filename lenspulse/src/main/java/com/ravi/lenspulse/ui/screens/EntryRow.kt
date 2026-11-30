package com.ravi.lenspulse.ui.screens

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.LogEntry
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.Severity
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.ui.kit.Describe
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui

/**
 * The one row layout used for every entry, everywhere:
 * `+12.3s ┃ [BADGE] title`
 * `       ┃ subtitle`
 * Time column is fixed width so the rail forms one continuous line down the screen.
 */
@SuppressLint("ViewConstructor")
class EntryRow(private val ui: Ui, private val dense: Boolean = false) : LinearLayout(ui.ctx) {
    private val time = ui.text("", Ui.T.Caption, ui.time).apply {
        typeface = ui.mono
        gravity = Gravity.END
    }
    private val rail = View(ui.ctx)
    private val badge = ui.pill("", ui.text3)
    private val method = ui.pill("", ui.text3)
    private val title = ui.text("", Ui.T.Body, lines = 2)
    private val sub = ui.text("", Ui.T.Sub, lines = 2)

    init {
        orientation = HORIZONTAL
        val v = if (dense) 6 else 8
        setPadding(ui.dp(8), ui.dp(v), ui.dp(16), ui.dp(v))
        addView(time, LayoutParams(ui.dp(54), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(3) })
        addView(rail, LayoutParams(ui.dp(3), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            leftMargin = ui.dp(8); rightMargin = ui.dp(10)
        })
        val head = ui.row(Gravity.CENTER_VERTICAL, badge, method, title)
        method.layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.dp(4) }
        title.layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = ui.dp(8) }
        val col = ui.column(head, sub)
        sub.layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = ui.dp(3)
        }
        addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun bind(e: PulseEntry, sessionStart: Long, appPackages: List<String>) {
        time.text = Format.offset(e.time - sessionStart)
        val c = ui.railColor(e)
        rail.background = ui.rounded(if (e is LogEntry && e.severity <= Severity.DEBUG) ui.tint(c, 0.35f) else c, 2)
        badge.text = Describe.badge(e)
        badge.setTextColor(c)
        badge.background = ui.rounded(ui.tint(c, 0.13f), 6)
        if (e is NetworkEntry) {
            method.visibility = View.VISIBLE
            method.text = e.method
            method.setTextColor(ui.text2)
            method.background = ui.rounded(ui.surface2, 6)
            title.text = e.path
            title.typeface = ui.mono
            title.textSize = 13f
        } else {
            method.visibility = View.GONE
            title.text = Describe.title(e, appPackages)
            val monoTitle = e is LogEntry
            title.typeface = if (monoTitle) ui.mono else if (e is StageEntry || e is CrashEntry) ui.medium else android.graphics.Typeface.DEFAULT
            title.textSize = if (monoTitle) 12.5f else 14f
        }
        title.setTextColor(when {
            e.severity == Severity.ERROR -> ui.error
            e is LogEntry && e.severity <= Severity.DEBUG -> ui.text2
            else -> ui.text
        })
        val s = Describe.subtitle(e, appPackages)
        sub.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
        sub.text = s
        sub.typeface = if (e is LogEntry) ui.mono else android.graphics.Typeface.DEFAULT
        setBackgroundColor(if (e is CrashEntry) ui.tint(ui.error, 0.06f) else 0)
    }

    companion object {
        /** Full-width stage divider: `◆ checkout_started   +12.3s` */
        fun stageHeader(ui: Ui): TextView = ui.text("", Ui.T.Sub, ui.accent).apply {
            typeface = ui.medium
            letterSpacing = 0.02f
            setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(6))
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        fun stageText(e: StageEntry, start: Long) = "◆  ${e.name}   ${Format.offset(e.time - start)}"
    }
}
