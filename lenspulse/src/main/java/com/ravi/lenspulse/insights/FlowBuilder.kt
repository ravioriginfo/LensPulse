package com.ravi.lenspulse.insights

import com.ravi.lenspulse.model.AnrEntry
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.ExitEntry
import com.ravi.lenspulse.model.LifecycleEntry
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.model.TapEntry
import com.ravi.lenspulse.model.TraceEntry

/** Flat rows for the Flow tab: screens -> what ran there; taps -> the code they triggered. */
sealed class FlowRow {
    abstract val key: String

    data class Screen(val entry: ScreenEntry, val dwellMs: Long, val crashed: Boolean) : FlowRow() {
        override val key get() = "s${entry.id}"
    }

    data class Stage(val entry: StageEntry) : FlowRow() {
        override val key get() = "g${entry.id}"
    }

    data class Tap(val entry: TapEntry, val triggered: Int) : FlowRow() {
        override val key get() = "t${entry.id}"
    }

    data class Call(
        val trace: TraceEntry,
        val node: CallNode,
        val depth: Int,
        /** Duration of the root call; bars are relative to it. */
        val rootUs: Long,
        val expandable: Boolean,
        val expanded: Boolean,
        override val key: String,
    ) : FlowRow()

    /** Lifecycle callback timing, shown only when no code-flow traces exist (plugin not applied). */
    data class Lifecycle(val entry: LifecycleEntry) : FlowRow() {
        override val key get() = "l${entry.id}"
    }

    data class Issue(val entry: PulseEntry) : FlowRow() {
        override val key get() = "i${entry.id}"
    }
}

object FlowBuilder {
    /** Main-thread code starting this soon after a tap is attributed to it. */
    const val TAP_WINDOW_MS = 800L

    /**
     * @param toggled keys whose expansion differs from the default (roots open, deeper closed).
     */
    fun build(entries: List<PulseEntry>, toggled: Set<String>, endTime: Long): List<FlowRow> {
        val rows = ArrayList<FlowRow>()
        val hasTraces = entries.any { it is TraceEntry }
        val screens = entries.filterIsInstance<ScreenEntry>()
        val crash = entries.lastOrNull { it is CrashEntry }
        var lastTap: TapEntry? = null
        var tapRowIndex = -1
        var tapCount = 0
        var lastScreenName: String? = null

        fun closeTap() {
            val t = lastTap ?: return
            if (tapRowIndex >= 0) rows[tapRowIndex] = FlowRow.Tap(t, tapCount)
            lastTap = null
            tapRowIndex = -1
            tapCount = 0
        }

        for (e in entries) {
            when (e) {
                is ScreenEntry -> {
                    closeTap()
                    if (e.name == lastScreenName) continue
                    lastScreenName = e.name
                    val next = screens.firstOrNull { it.time > e.time && it.name != e.name }
                    val leftAt = next?.time ?: crash?.time ?: endTime
                    rows.add(FlowRow.Screen(e, leftAt - e.time,
                        crash != null && crash.time >= e.time && crash.time <= leftAt))
                }
                is StageEntry -> rows.add(FlowRow.Stage(e))
                is TapEntry -> {
                    closeTap()
                    lastTap = e
                    tapRowIndex = rows.size
                    rows.add(FlowRow.Tap(e, 0))
                }
                is TraceEntry -> {
                    val tap = lastTap
                    val underTap = tap != null && e.mainThread && e.time - tap.time in 0..TAP_WINDOW_MS
                    if (!underTap) closeTap() else tapCount++
                    addCall(rows, e, e.root, if (underTap) 1 else 0, e.root.durUs, "c${e.id}", toggled, 0)
                }
                is LifecycleEntry -> if (!hasTraces && e.durationMs >= 0 && e.component != "App") {
                    rows.add(FlowRow.Lifecycle(e))
                }
                is CrashEntry, is AnrEntry, is ExitEntry -> rows.add(FlowRow.Issue(e))
                is NetworkEntry -> if (e.failed) rows.add(FlowRow.Issue(e))
                else -> Unit
            }
        }
        closeTap()
        return rows
    }

    private fun addCall(
        rows: MutableList<FlowRow>,
        trace: TraceEntry,
        node: CallNode,
        depth: Int,
        rootUs: Long,
        key: String,
        toggled: Set<String>,
        level: Int,
    ) {
        val expandable = node.children.isNotEmpty()
        val defaultOpen = level == 0
        val expanded = expandable && (defaultOpen xor (key in toggled))
        rows.add(FlowRow.Call(trace, node, depth, rootUs, expandable, expanded, key))
        if (expanded) {
            node.children.forEachIndexed { i, c ->
                addCall(rows, trace, c, depth + 1, rootUs, "$key.$i", toggled, level + 1)
            }
        }
    }
}
