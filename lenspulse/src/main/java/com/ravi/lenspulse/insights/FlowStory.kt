package com.ravi.lenspulse.insights

import com.ravi.lenspulse.model.AnrEntry
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.ExitEntry
import com.ravi.lenspulse.model.LogEntry
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.model.Severity
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.model.TapEntry
import com.ravi.lenspulse.model.TraceEntry

/**
 * The session told as a story: one chapter per screen, a few plain steps per chapter
 * ("Opened", "Tapped X", "Stage", "Crashed"), each with the code it ran and what came of it.
 */
data class Chapter(
    val index: Int,
    val screen: ScreenEntry?,
    val dwellMs: Long,
    val crashed: Boolean,
    val steps: List<Step>,
) {
    val title: String get() = screen?.name ?: "App start"
}

enum class StepKind { OPENED, TAP, STAGE, CRASH, FREEZE, EXIT, BACKGROUND }

data class Step(
    val kind: StepKind,
    val time: Long,
    /** "Opened", "Tapped “Add to cart”", "checkout_started", "IllegalStateException: …" */
    val title: String,
    /** Meaningful functions in call order, lambda wrappers removed: ["onCartClicked", "CartRepository.add"]. */
    val chain: List<String>,
    /** Background work this step started (thread pools, network threads). */
    val bgChain: List<String> = emptyList(),
    /** Main-thread time spent in this step's code. */
    val mainUs: Long,
    val requests: Int,
    val failedRequests: Int,
    val errors: Int,
    val warnings: Int,
    /** Root calls to show as the expandable tree. */
    val traces: List<TraceEntry>,
    /** Entry to open on tap when there is no tree (tap, stage, crash...). */
    val entry: PulseEntry?,
    val endTime: Long,
) {
    val slow: Boolean get() = mainUs >= 16_000
}

object FlowStory {

    fun build(entries: List<PulseEntry>, endTime: Long, screenClassOf: (String) -> String = { it }): List<Chapter> {
        // 1) Cut the session into chapters at each screen change.
        data class Raw(val screen: ScreenEntry?, val items: MutableList<PulseEntry> = ArrayList())
        val raws = ArrayList<Raw>()
        var cur = Raw(null)
        raws.add(cur)
        for (e in entries) {
            if (e is ScreenEntry) {
                if (cur.screen?.name == e.name) continue
                cur = Raw(e)
                raws.add(cur)
            } else {
                cur.items.add(e)
            }
        }
        if (raws.first().items.none { it is TraceEntry || it is CrashEntry }) raws.removeAt(0)

        // An activity that only hosts fragments says little on its own: fold it into its first
        // fragment ("AddressFragment · fragment in CheckoutActivity" opens with Checkout's onCreate).
        var k = 0
        while (k < raws.size - 1) {
            val a = raws[k]
            val b = raws[k + 1]
            val bs = b.screen
            if (a.screen != null && !a.screen.isFragment && bs != null && bs.isFragment &&
                bs.host == a.screen.name && a.items.none { it is TapEntry }
            ) {
                b.items.addAll(0, a.items)
                raws[k + 1] = Raw(bs.copy(time = a.screen.time), b.items)
                raws.removeAt(k)
            } else {
                k++
            }
        }

        val crash = entries.lastOrNull { it is CrashEntry }
        return raws.mapIndexed { i, raw ->
            val start = raw.screen?.time ?: raw.items.firstOrNull()?.time ?: endTime
            val end = raws.getOrNull(i + 1)?.screen?.time ?: crash?.time ?: endTime
            Chapter(
                index = i + 1,
                screen = raw.screen,
                dwellMs = (end - start).coerceAtLeast(0),
                crashed = crash != null && crash.time in start..end,
                steps = steps(raw.items, end),
            )
        }
    }

    /** 2) Within a chapter, group everything under the step that caused it. */
    private fun steps(items: List<PulseEntry>, chapterEnd: Long): List<Step> {
        class B(val kind: StepKind, val time: Long, val title: String, val entry: PulseEntry?) {
            val traces = ArrayList<TraceEntry>()
            val bg = ArrayList<TraceEntry>()
            var requests = 0; var failed = 0; var errors = 0; var warnings = 0
        }
        val out = ArrayList<B>()
        var current = B(StepKind.OPENED, items.firstOrNull()?.time ?: chapterEnd, "Opened", null)
        out.add(current)

        for (e in items) {
            when (e) {
                is TapEntry -> {
                    current = B(StepKind.TAP, e.time, "Tapped ${e.title}", e)
                    out.add(current)
                }
                is StageEntry -> out.add(B(StepKind.STAGE, e.time, e.name, e))
                is CrashEntry -> out.add(B(StepKind.CRASH, e.time,
                    e.rootCause.type.substringAfterLast('.') + (e.rootCause.message?.let { ": $it" } ?: ""), e))
                is AnrEntry -> out.add(B(StepKind.FREEZE, e.time,
                    (if (e.severe) "Not responding " else "UI froze ") + fmtMs(e.blockedMs), e))
                is ExitEntry -> if (e.important) out.add(B(StepKind.EXIT, e.time, "Previous run: ${e.reason}", e))
                is TraceEntry -> if (e.mainThread) current.traces.add(e) else current.bg.add(e)
                is NetworkEntry -> {
                    current.requests++
                    if (e.failed) current.failed++
                }
                is LogEntry -> when (e.severity) {
                    Severity.ERROR -> current.errors++
                    Severity.WARN -> current.warnings++
                    else -> Unit
                }
                else -> Unit
            }
        }

        return out.mapIndexedNotNull { i, b ->
            val traces = b.traces + b.bg
            val empty = traces.isEmpty() && b.requests == 0 && b.errors == 0
            if (b.kind == StepKind.OPENED && empty) return@mapIndexedNotNull null
            Step(
                kind = b.kind,
                time = b.time,
                title = b.title,
                chain = chain(b.traces).ifEmpty { chain(b.bg) },
                bgChain = if (b.traces.isEmpty()) emptyList() else chain(b.bg, 2),
                mainUs = b.traces.sumOf { it.root.durUs },
                requests = b.requests,
                failedRequests = b.failed,
                errors = b.errors,
                warnings = b.warnings,
                traces = traces,
                entry = b.entry,
                endTime = out.getOrNull(i + 1)?.time ?: chapterEnd,
            )
        }
    }

    /**
     * The functions that tell what happened, in order: lambda wrappers are replaced by what they
     * call, and each root contributes itself plus its first meaningful callees.
     */
    fun chain(traces: List<TraceEntry>, max: Int = 4): List<String> {
        val out = LinkedHashSet<String>()
        for (t in traces) {
            for (n in meaningful(t.root)) {
                out.add(n.name)
                n.children.firstOrNull()?.let { c -> meaningful(c).firstOrNull()?.let { out.add(it.name) } }
                if (out.size >= max) break
            }
            if (out.size >= max) break
        }
        // A bare lambda ("onCreate λ") says nothing when real functions are present.
        val named = out.filter { !it.endsWith(" λ") }
        return named.ifEmpty { out.toList() }.take(max)
    }

    /**
     * Drops the class where the reader already knows it: the chapter's own screen class, or the
     * same class as the previous item. `PermissionsFragment.onNext → PermissionsFragment.optIn`
     * inside the PermissionsFragment chapter reads `onNext → optIn`.
     */
    fun readable(chain: List<String>, screen: String?): List<String> {
        var prevCls: String? = null
        return chain.map { full ->
            val dot = full.indexOf('.')
            val cls = if (dot > 0) full.substring(0, dot) else ""
            val m = if (dot > 0) full.substring(dot + 1) else full
            val out = if (cls.isEmpty() || cls == screen || cls == prevCls) m else full
            prevCls = cls
            out
        }
    }

    private fun meaningful(n: CallNode): List<CallNode> =
        if (n.name.endsWith(" λ") && n.children.isNotEmpty()) n.children.flatMap(::meaningful) else listOf(n)

    private fun fmtMs(ms: Long) = if (ms < 1000) "${ms}ms" else String.format(java.util.Locale.US, "%.1fs", ms / 1000.0)
}
