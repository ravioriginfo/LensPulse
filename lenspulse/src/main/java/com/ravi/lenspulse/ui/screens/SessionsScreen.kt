package com.ravi.lenspulse.ui.screens

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ravi.lenspulse.model.Session
import com.ravi.lenspulse.ui.Host
import com.ravi.lenspulse.ui.Screen
import com.ravi.lenspulse.ui.ScreenData
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.kit.weight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Past launches of the app. Crashed ones are tinted and carry the exception title. */
class SessionsScreen(private val host: Host) : Screen {
    private val ui = host.ui
    private val adapter = Adapter()
    private var viewing: String? = null
    private val empty = ui.empty("No sessions yet", "Each app launch becomes a session you can reopen here.")

    override val view: View = FrameLayout(ui.ctx).apply {
        addView(RecyclerView(ui.ctx).apply {
            layoutManager = LinearLayoutManager(ui.ctx)
            adapter = this@SessionsScreen.adapter
            setPadding(0, ui.dp(8), 0, ui.dp(16))
            clipToPadding = false
        }, ui.frameMatch())
        addView(empty, ui.frameMatch())
    }

    override fun bind(data: ScreenData) {
        viewing = data.session.id
    }

    override fun onShown() = reload()

    private fun reload() {
        host.scope.launch {
            val list = withContext(Dispatchers.IO) {
                host.rt.writer.flushNow()
                host.rt.repo.list()
            }
            adapter.submitList(list)
            empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private inner class Adapter : ListAdapter<Session, Holder>(DIFF) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder()
        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))
    }

    private inner class Holder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val day = ui.text("", Ui.T.Body).apply { typeface = ui.medium }
        private val badge = ui.pill("", ui.ok)
        private val meta = ui.text("", Ui.T.Caption, lines = 1)
        private val crash = ui.text("", Ui.T.Sub, ui.error, lines = 2)
        private val counts = ui.text("", Ui.T.MonoSub)

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(ui.dp(16), ui.dp(5), ui.dp(16), ui.dp(5))
                }
                setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
                addView(ui.row(Gravity.CENTER_VERTICAL, day.apply { weight(1f) }, counts, badge))
                badge.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.dp(8) }
                addView(meta, ui.lp(match = true).apply { topMargin = ui.dp(4) })
                addView(crash, ui.lp(match = true).apply { topMargin = ui.dp(6) })
            }
        }

        fun bind(s: Session) {
            val live = s.id == host.rt.session.id
            val open = s.id == viewing
            day.text = Format.day(s.startTime)
            meta.text = "${Format.duration(s.durationMs)}  ·  ${s.appVersion}  ·  ${s.device}"
            counts.text = "${Format.count(s.entryCount)} ev" + if (s.errorCount > 0) " · ${s.errorCount} err" else ""
            counts.setTextColor(if (s.errorCount > 0) ui.error else ui.text3)
            badge.visibility = if (live || s.crashed || open) View.VISIBLE else View.GONE
            when {
                live -> { badge.text = "LIVE"; badge.setTextColor(ui.ok); badge.background = ui.rounded(ui.tint(ui.ok, 0.13f), 6) }
                s.crashed -> { badge.text = "CRASH"; badge.setTextColor(ui.error); badge.background = ui.rounded(ui.tint(ui.error, 0.13f), 6) }
                else -> { badge.text = "OPEN"; badge.setTextColor(ui.accent); badge.background = ui.rounded(ui.tint(ui.accent, 0.13f), 6) }
            }
            crash.visibility = if (s.crashed && s.crashTitle != null) View.VISIBLE else View.GONE
            crash.text = s.crashTitle
            itemView.background = ui.ripple(
                ui.rounded(if (s.crashed) ui.tint(ui.error, 0.05f) else ui.surface, 14,
                    when { open -> ui.accent; s.crashed -> ui.tint(ui.error, 0.3f); else -> ui.line }), 14)
            itemView.setOnClickListener { host.openSession(s, focusCrash = false) }
        }
    }

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<Session>() {
            override fun areItemsTheSame(a: Session, b: Session) = a.id == b.id
            override fun areContentsTheSame(a: Session, b: Session) = a == b
        }
    }
}
