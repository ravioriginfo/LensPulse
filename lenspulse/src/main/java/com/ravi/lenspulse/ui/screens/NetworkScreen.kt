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
import com.ravi.lenspulse.R
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.ui.Host
import com.ravi.lenspulse.ui.Screen
import com.ravi.lenspulse.ui.ScreenData
import com.ravi.lenspulse.ui.kit.Format
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.kit.weight
import com.ravi.lenspulse.ui.widget.DurationBar

/** HTTP calls, newest first. Status + method pills, path, and a duration bar scaled to the slowest. */
class NetworkScreen(private val host: Host) : Screen {
    private val ui = host.ui
    private var lastData: ScreenData? = null
    private var failedOnly = false
    private var maxMs = 1L
    private val adapter = Adapter()
    private val summary = ui.text("", Ui.T.Caption)
    private val toggle = ui.text("", Ui.T.Sub)
    private val empty = ui.empty("No HTTP calls yet",
        "Add the interceptor:\nOkHttpClient.Builder().addInterceptor(LensPulseInterceptor())")

    override val view: View = buildView()

    private fun buildView(): View {
        val root = LinearLayout(ui.ctx).apply { orientation = LinearLayout.VERTICAL }
        toggle.apply {
            typeface = ui.medium
            setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
            setOnClickListener { failedOnly = !failedOnly; render() }
        }
        val head = ui.row(Gravity.CENTER_VERTICAL, summary.apply { weight(1f) }, toggle)
        head.setPadding(ui.dp(16), ui.dp(10), ui.dp(12), ui.dp(10))
        root.addView(head, ui.lp(match = true))
        root.addView(ui.divider())
        val list = RecyclerView(ui.ctx).apply {
            layoutManager = LinearLayoutManager(ui.ctx)
            adapter = this@NetworkScreen.adapter
            itemAnimator = null
        }
        val frame = FrameLayout(ui.ctx)
        frame.addView(list, ui.frameMatch())
        frame.addView(empty, ui.frameMatch())
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    override fun bind(data: ScreenData) {
        lastData = data
        render()
    }

    private fun render() {
        val d = lastData ?: return
        val all = d.entries.filterIsInstance<NetworkEntry>()
        val failed = all.count { it.failed }
        maxMs = all.maxOfOrNull { it.durationMs }?.coerceAtLeast(1) ?: 1
        val shown = (if (failedOnly) all.filter { it.failed } else all).asReversed()
        summary.text = "${all.size} calls · $failed failed"
        toggle.text = if (failedOnly) "Show all" else "Failed only"
        toggle.setTextColor(if (failedOnly) ui.surface else ui.text2)
        toggle.background = if (failedOnly) ui.rounded(ui.text, 14) else ui.rounded(ui.surface, 14, ui.line)
        toggle.visibility = if (failed > 0 || failedOnly) View.VISIBLE else View.GONE
        adapter.submitList(shown)
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private inner class Adapter : ListAdapter<NetworkEntry, Holder>(DIFF) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder()
        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(getItem(position))
    }

    private inner class Holder : RecyclerView.ViewHolder(LinearLayout(ui.ctx)) {
        private val status = ui.pill("", ui.text3)
        private val method = ui.pill("", ui.text2)
        private val path = ui.text("", Ui.T.Mono, lines = 2)
        private val meta = ui.text("", Ui.T.Caption, lines = 1)
        private val dur = ui.text("", Ui.T.MonoSub)
        private val bar = DurationBar(ui.ctx, ui, 3)

        init {
            (itemView as LinearLayout).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10))
                background = ui.ripple(null, 0)
                val head = ui.row(Gravity.CENTER_VERTICAL, status, method, path, dur)
                method.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = ui.dp(4) }
                path.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = ui.dp(8); rightMargin = ui.dp(8) }
                addView(head, ui.lp(match = true))
                addView(meta, ui.lp(match = true).apply { topMargin = ui.dp(4) })
                addView(bar, ui.lp(match = true).apply { topMargin = ui.dp(8) })
            }
        }

        fun bind(e: NetworkEntry) {
            val c = when {
                e.error != null || e.code < 0 || e.code >= 500 -> ui.error
                e.code >= 400 -> ui.warn
                e.code >= 300 -> ui.color(R.color.lp_info)
                else -> ui.ok
            }
            status.text = if (e.code > 0) e.code.toString() else "ERR"
            status.setTextColor(c)
            status.background = ui.rounded(ui.tint(c, 0.13f), 6)
            method.text = e.method
            method.background = ui.rounded(ui.surface2, 6)
            path.text = e.path
            path.setTextColor(if (e.failed) c else ui.text)
            val start = lastData?.session?.startTime ?: e.time
            meta.text = listOfNotNull(e.host, Format.offset(e.time - start),
                Format.bytes(e.responseBytes).takeIf { e.responseBytes >= 0 }, e.error).joinToString("  ·  ")
            dur.text = Format.duration(e.durationMs)
            dur.setTextColor(if (e.durationMs >= 1_000) ui.warn else ui.text2)
            bar.set(e.durationMs.toFloat() / maxMs, if (e.durationMs >= 1_000) ui.warn else ui.tint(ui.color(R.color.lp_network), 0.8f))
            itemView.setOnClickListener { host.openDetail(e) }
        }
    }

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<NetworkEntry>() {
            override fun areItemsTheSame(a: NetworkEntry, b: NetworkEntry) = a.id == b.id
            override fun areContentsTheSame(a: NetworkEntry, b: NetworkEntry) = a == b
        }
    }
}
