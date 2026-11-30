package com.ravi.lenspulse.insights

import com.ravi.lenspulse.core.PulseStore
import com.ravi.lenspulse.model.AnrEntry
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.Health
import com.ravi.lenspulse.model.Kind
import com.ravi.lenspulse.model.LifecycleEntry
import com.ravi.lenspulse.model.LogEntry
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.model.Severity
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.model.TraceEntry

/** Everything the Insights tab shows, computed in one pass-ish over the entries. Pure & testable. */
data class Insights(
    val startTime: Long,
    val endTime: Long,
    val health: Health,
    val total: Int,
    val activity: Activity,
    val journey: List<JourneyStep>,
    val network: NetworkStats,
    val topTags: List<TagCount>,
    val slowCalls: List<SlowCall>,
    val slowLifecycle: List<LifecycleEntry>,
    val lastCrash: CrashEntry?,
    val stages: List<StageEntry>,
) {
    val durationMs: Long get() = (endTime - startTime).coerceAtLeast(0)
}

/** Events per bucket, split by severity band, for the stacked sparkline. */
data class Activity(val bucketMs: Long, val start: Long, val errors: IntArray, val warnings: IntArray, val other: IntArray) {
    val size: Int get() = other.size
    val peak: Int get() = (0 until size).maxOfOrNull { errors[it] + warnings[it] + other[it] } ?: 0
}

data class JourneyStep(
    val screen: String,
    val isFragment: Boolean,
    val enteredAt: Long,
    val dwellMs: Long,
    /** Session ended (crash) while on this screen. */
    val crashedHere: Boolean,
    val issues: Int,
)

data class NetworkStats(
    val count: Int,
    val failures: Int,
    val p50: Long,
    val p95: Long,
    val slowest: NetworkEntry?,
    /** 2xx, 3xx, 4xx, 5xx, failed */
    val statusBuckets: IntArray,
)

data class TagCount(val tag: String, val count: Int, val errors: Int)

data class SlowCall(val name: String, val durMs: Double, val count: Int, val thread: String, val entryId: Long)

object InsightsEngine {

    fun compute(entries: List<PulseEntry>, sessionStart: Long, now: Long): Insights {
        val start = minOf(sessionStart, entries.firstOrNull()?.time ?: sessionStart)
        val end = maxOf(now, entries.lastOrNull()?.time ?: now)
        val crash = entries.lastOrNull { it is CrashEntry } as CrashEntry?
        return Insights(
            startTime = start,
            endTime = end,
            health = PulseStore.healthOf(entries),
            total = entries.size,
            activity = activity(entries, start, end),
            journey = journey(entries, end, crash),
            network = network(entries.filterIsInstance<NetworkEntry>()),
            topTags = topTags(entries.filterIsInstance<LogEntry>()),
            slowCalls = slowCalls(entries.filterIsInstance<TraceEntry>()),
            slowLifecycle = entries.filterIsInstance<LifecycleEntry>()
                .filter { it.durationMs >= 100 }.sortedByDescending { it.durationMs }.take(3),
            lastCrash = crash,
            stages = entries.filterIsInstance<StageEntry>(),
        )
    }

    fun activity(entries: List<PulseEntry>, start: Long, end: Long, maxBuckets: Int = 48): Activity {
        val span = (end - start).coerceAtLeast(1)
        val bucket = maxOf(5_000L, ceilDiv(span, maxBuckets.toLong()))
        val n = (ceilDiv(span, bucket)).toInt().coerceIn(1, maxBuckets)
        val err = IntArray(n); val warn = IntArray(n); val other = IntArray(n)
        for (e in entries) {
            if (e.kind == Kind.TRACE || e.kind == Kind.LIFECYCLE) continue
            val i = ((e.time - start) / bucket).toInt().coerceIn(0, n - 1)
            when (e.severity) {
                Severity.ERROR -> err[i]++
                Severity.WARN -> warn[i]++
                else -> other[i]++
            }
        }
        return Activity(bucket, start, err, warn, other)
    }

    fun journey(entries: List<PulseEntry>, end: Long, crash: CrashEntry?): List<JourneyStep> {
        val screens = entries.filterIsInstance<ScreenEntry>()
        val steps = ArrayList<JourneyStep>()
        screens.forEachIndexed { i, s ->
            val prev = steps.lastOrNull()
            if (prev != null && prev.screen == s.name) return@forEachIndexed
            val next = screens.drop(i + 1).firstOrNull { it.name != s.name }
            val leftAt = next?.time ?: (crash?.time ?: end)
            val issues = entries.count { it.time >= s.time && it.time < leftAt && it.severity == Severity.ERROR }
            steps.add(JourneyStep(s.name, s.isFragment, s.time, leftAt - s.time,
                crashedHere = crash != null && crash.time >= s.time && crash.time <= leftAt,
                issues = issues))
        }
        return steps
    }

    fun network(calls: List<NetworkEntry>): NetworkStats {
        val buckets = IntArray(5)
        calls.forEach {
            val i = when {
                it.error != null || it.code < 0 -> 4
                it.code >= 500 -> 3
                it.code >= 400 -> 2
                it.code >= 300 -> 1
                else -> 0
            }
            buckets[i]++
        }
        val sorted = calls.map { it.durationMs }.sorted()
        fun pct(p: Double) = if (sorted.isEmpty()) 0L else sorted[((sorted.size - 1) * p).toInt()]
        return NetworkStats(calls.size, calls.count { it.failed }, pct(0.5), pct(0.95),
            calls.maxByOrNull { it.durationMs }, buckets)
    }

    fun topTags(logs: List<LogEntry>, n: Int = 4): List<TagCount> =
        logs.groupBy { it.tag }
            .map { (tag, l) -> TagCount(tag, l.size, l.count { it.severity == Severity.ERROR }) }
            .sortedWith(compareByDescending<TagCount> { it.errors }.thenByDescending { it.count })
            .take(n)

    /** Slowest single functions (roots or nested) on the main thread. */
    fun slowCalls(traces: List<TraceEntry>, n: Int = 5): List<SlowCall> {
        val out = ArrayList<SlowCall>()
        for (t in traces) {
            if (!t.mainThread) continue
            t.root.selfAndDescendants().forEach { node ->
                val avg = node.durMs / node.count
                if (avg >= 4.0) out.add(SlowCall(node.name, avg, node.count, t.thread, t.id))
            }
        }
        return out.sortedByDescending { it.durMs }.distinctBy { it.name }.take(n)
    }

    /** "What happened before": the useful entries right before [target] (no debug noise). */
    fun breadcrumbs(entries: List<PulseEntry>, target: PulseEntry, n: Int = 20): List<PulseEntry> {
        val idx = entries.indexOfFirst { it.id == target.id }.let { if (it < 0) entries.size else it }
        return entries.subList(0, idx).asReversed().asSequence()
            .filter { isUseful(it) }
            .take(n).toList().asReversed()
    }

    fun isUseful(e: PulseEntry): Boolean = when (e) {
        is LogEntry -> e.level >= 4
        is LifecycleEntry -> e.component == "App" || e.event == "onCreate" || e.durationMs >= 100
        is TraceEntry -> e.root.durUs >= 16_000 || e.root.children.isNotEmpty()
        else -> true
    }

    fun totalNodes(n: CallNode): Int = 1 + n.children.sumOf { totalNodes(it) }

    private fun ceilDiv(a: Long, b: Long) = (a + b - 1) / b

    /** Exposed for tests. */
    internal fun anrCount(entries: List<PulseEntry>) = entries.count { it is AnrEntry }
}
