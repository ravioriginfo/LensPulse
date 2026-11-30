package com.ravi.lenspulse.insights

import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.model.TapEntry
import com.ravi.lenspulse.model.TraceEntry

/** Every traced function, grouped by class like a source file: the "code map". */
data class MethodStat(
    val cls: String,
    /** Method part, e.g. "initSdk", "onCreate λ", "onCreate › onClick". */
    val name: String,
    val calls: Int,
    val totalUs: Long,
    val maxUs: Long,
    val firstAt: Long,
    val lastAt: Long,
    val mainThread: Boolean,
    val callers: List<String>,
    val callees: List<String>,
    val screens: List<String>,
    /** Tap labels that triggered this function (directly or through callers). */
    val taps: List<String>,
    val lastTraceId: Long,
) {
    val avgUs: Long get() = if (calls == 0) 0 else totalUs / calls
    val fullName: String get() = if (cls.isEmpty()) name else "$cls.$name"
}

data class ClassStat(
    val name: String,
    val methods: List<MethodStat>,
    val calls: Int,
    val totalUs: Long,
    val firstAt: Long,
) {
    val hottestUs: Long get() = methods.maxOfOrNull { it.avgUs } ?: 0
}

object CodeMap {

    fun split(fullName: String): Pair<String, String> {
        val dot = fullName.indexOf('.')
        return if (dot <= 0) "" to fullName else fullName.substring(0, dot) to fullName.substring(dot + 1)
    }

    fun build(entries: List<PulseEntry>): List<ClassStat> {
        class Acc(val cls: String, val name: String) {
            var calls = 0; var total = 0L; var max = 0L
            var first = Long.MAX_VALUE; var last = 0L; var main = false; var traceId = 0L
            val callers = LinkedHashSet<String>(); val callees = LinkedHashSet<String>()
            val screens = LinkedHashSet<String>(); val taps = LinkedHashSet<String>()
        }
        val acc = LinkedHashMap<String, Acc>()
        var screen: String? = null
        var lastTap: TapEntry? = null

        fun visit(n: CallNode, parent: CallNode?, t: TraceEntry, tap: String?) {
            val (cls, m) = split(n.name)
            val a = acc.getOrPut(n.name) { Acc(cls, m) }
            a.calls += n.count
            a.total += n.durUs
            a.max = maxOf(a.max, n.durUs / n.count.coerceAtLeast(1))
            a.first = minOf(a.first, n.startMs)
            if (n.startMs >= a.last) {
                a.last = n.startMs
                a.traceId = t.id
            }
            a.main = a.main || t.mainThread
            parent?.let { a.callers.add(it.name) }
            n.children.forEach { a.callees.add(it.name) }
            screen?.let { a.screens.add(it) }
            tap?.let { a.taps.add(it) }
            n.children.forEach { visit(it, n, t, tap) }
        }

        for (e in entries) {
            when (e) {
                is ScreenEntry -> screen = e.name
                is TapEntry -> lastTap = e
                is TraceEntry -> {
                    val tap = lastTap?.takeIf { e.mainThread && e.time - it.time in 0..FlowBuilder.TAP_WINDOW_MS }
                    visit(e.root, null, e, tap?.title)
                }
                else -> Unit
            }
        }

        return acc.values.groupBy { it.cls }.map { (cls, list) ->
            val methods = list.sortedBy { it.first }.map { a ->
                MethodStat(a.cls, a.name, a.calls, a.total, a.max, a.first, a.last, a.main,
                    a.callers.toList(), a.callees.toList(), a.screens.toList(), a.taps.toList(), a.traceId)
            }
            ClassStat(cls.ifEmpty { "manual" }, methods, methods.sumOf { it.calls },
                // Class time = time in its methods excluding calls between its own methods.
                methods.filter { m -> m.callers.none { split(it).first == m.cls } }.sumOf { it.totalUs },
                methods.minOf { it.firstAt })
        }.sortedBy { it.firstAt }
    }
}
