package com.ravi.lenspulse.ui.kit

import com.ravi.lenspulse.insights.StackFrames
import com.ravi.lenspulse.model.AnrEntry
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
import com.ravi.lenspulse.model.TraceEntry

/** One wording for each entry, used by every list, sheet and export. */
object Describe {

    /** Short fixed-width badge: the first thing the eye scans. */
    fun badge(e: PulseEntry): String = when (e) {
        is LogEntry -> e.levelChar.toString()
        is CrashEntry -> "CRASH"
        is AnrEntry -> if (e.severe) "ANR" else "FREEZE"
        is ExitEntry -> "EXIT"
        is LifecycleEntry -> "LIFE"
        is ScreenEntry -> "SCREEN"
        is TapEntry -> "TAP"
        is NetworkEntry -> if (e.code > 0) e.code.toString() else "ERR"
        is StageEntry -> "STAGE"
        is EventEntry -> "EVENT"
        is TraceEntry -> "CODE"
    }

    fun title(e: PulseEntry, appPackages: List<String> = emptyList()): String = when (e) {
        is LogEntry -> e.message.lineSequence().firstOrNull().orEmpty()
        is CrashEntry -> e.rootCause.let { Format.simpleClass(it.type) + (it.message?.let { m -> ": $m" } ?: "") }
        is AnrEntry -> (if (e.severe) "App not responding · main thread blocked " else "Main thread froze ") +
            Format.duration(e.blockedMs)
        is ExitEntry -> "Previous run ended: ${e.reason}"
        is LifecycleEntry -> "${e.component}.${e.event}" + if (e.durationMs >= 0) "  ${e.durationMs}ms" else ""
        is ScreenEntry -> e.name
        is TapEntry -> "Tap ${e.title}"
        is NetworkEntry -> "${e.method} ${e.path}"
        is StageEntry -> e.name
        is EventEntry -> e.name
        is TraceEntry -> e.root.name + (if (e.root.count > 1) " ×${e.root.count}" else "") +
            "  " + Format.durationUs(e.root.durUs)
    }

    fun subtitle(e: PulseEntry, appPackages: List<String> = emptyList()): String? = when (e) {
        is LogEntry -> e.tag + if (e.message.contains('\n')) "  · +${e.message.lines().size - 1} lines" else ""
        is CrashEntry -> {
            val where = StackFrames.firstAppFrame(e.rootCause.frames, appPackages)
                ?: StackFrames.firstAppFrame(e.error.frames, appPackages)
                ?: e.error.frames.firstOrNull()
            listOfNotNull(where?.let { "at " + StackFrames.short(it) }, "thread ${e.thread}").joinToString(" · ")
        }
        is AnrEntry -> StackFrames.firstAppFrame(e.mainStack, appPackages)?.let { "stuck in " + StackFrames.short(it) }
            ?: e.mainStack.firstOrNull()?.let { "at " + StackFrames.short(it) }
        is ExitEntry -> listOfNotNull(Format.day(e.exitTime), e.description).joinToString(" · ")
        is LifecycleEntry -> null
        is ScreenEntry -> if (e.isFragment) "fragment in ${e.host}" else "activity"
        is TapEntry -> listOfNotNull(e.screen, e.viewClass, e.viewId?.let { "#$it" }.takeIf { e.label != null },
            e.handler?.let { "→ $it" }).joinToString(" · ")
        is NetworkEntry -> listOfNotNull(e.host, Format.duration(e.durationMs),
            Format.bytes(e.responseBytes).takeIf { e.responseBytes >= 0 }, e.error).joinToString(" · ")
        is StageEntry -> null
        is EventEntry -> e.props.entries.take(4).joinToString("  ") { "${it.key}=${it.value}" }.ifEmpty { null }
        is TraceEntry -> buildString {
            append(if (e.mainThread) "main thread" else e.thread)
            if (e.root.children.isNotEmpty()) append(" · calls ").append(e.root.children.joinToString(", ") { it.name.substringAfterLast('.') }.take(80))
        }
    }

    /** Plain-text dump for copy / share. */
    fun full(e: PulseEntry): String = buildString {
        append(Format.clock(e.time)).append("  ").append(badge(e)).append("  ").append(e.thread).append('\n')
        when (e) {
            is LogEntry -> append(e.tag).append(": ").append(e.message)
            is CrashEntry -> {
                append(e.error.type).append(e.error.message?.let { ": $it" } ?: "").append('\n')
                e.error.frames.forEach { append("    at ").append(it).append('\n') }
                e.causes.forEach { c ->
                    append("Caused by: ").append(c.type).append(c.message?.let { ": $it" } ?: "").append('\n')
                    c.frames.forEach { append("    at ").append(it).append('\n') }
                }
            }
            is AnrEntry -> {
                append(title(e)).append('\n')
                e.mainStack.forEach { append("    at ").append(it).append('\n') }
            }
            is NetworkEntry -> {
                append(e.method).append(' ').append(e.url).append('\n')
                append("→ ").append(if (e.code > 0) e.code.toString() else "failed").append(" in ")
                    .append(e.durationMs).append("ms\n")
                e.error?.let { append("Error: ").append(it).append('\n') }
                if (e.requestHeaders.isNotEmpty()) {
                    append("\nRequest headers\n")
                    e.requestHeaders.forEach { (k, v) -> append(k).append(": ").append(v).append('\n') }
                }
                e.requestBody?.let { append("\nRequest body\n").append(it).append('\n') }
                if (e.responseHeaders.isNotEmpty()) {
                    append("\nResponse headers\n")
                    e.responseHeaders.forEach { (k, v) -> append(k).append(": ").append(v).append('\n') }
                }
                e.responseBody?.let { append("\nResponse body\n").append(it).append('\n') }
            }
            is TraceEntry -> appendTree(this, e.root, 0)
            else -> {
                append(title(e))
                subtitle(e)?.let { append('\n').append(it) }
            }
        }
    }.trimEnd()

    private fun appendTree(sb: StringBuilder, n: com.ravi.lenspulse.model.CallNode, depth: Int) {
        sb.append("  ".repeat(depth)).append(n.name)
        if (n.count > 1) sb.append(" ×").append(n.count)
        sb.append("  ").append(Format.durationUs(n.durUs)).append('\n')
        n.children.forEach { appendTree(sb, it, depth + 1) }
        if (n.dropped > 0) sb.append("  ".repeat(depth + 1)).append("… ").append(n.dropped).append(" more\n")
    }
}
