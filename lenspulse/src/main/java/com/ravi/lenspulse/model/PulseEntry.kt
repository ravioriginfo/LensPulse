package com.ravi.lenspulse.model

/** What kind of thing happened. Drives icon, rail colour and filter chips. */
enum class Kind { LOG, CRASH, LIFECYCLE, SCREEN, TAP, NETWORK, ANR, STAGE, EVENT, EXIT, TRACE }

enum class Severity { VERBOSE, DEBUG, INFO, WARN, ERROR }

/** One row of the unified session timeline. Immutable once recorded. */
sealed class PulseEntry {
    abstract val id: Long
    abstract val time: Long
    abstract val thread: String
    abstract val kind: Kind
    open val severity: Severity get() = Severity.INFO
}

data class LogEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    /** android.util.Log priority (2..7). */
    val level: Int,
    val tag: String,
    val message: String,
) : PulseEntry() {
    override val kind get() = Kind.LOG
    override val severity get() = when {
        level >= 6 -> Severity.ERROR
        level == 5 -> Severity.WARN
        level == 4 -> Severity.INFO
        level == 3 -> Severity.DEBUG
        else -> Severity.VERBOSE
    }
    val levelChar: Char get() = "??VDIWEFA".getOrElse(level) { '?' }
}

data class ThrowableInfo(val type: String, val message: String?, val frames: List<String>)

data class CrashEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    val error: ThrowableInfo,
    val causes: List<ThrowableInfo>,
) : PulseEntry() {
    override val kind get() = Kind.CRASH
    override val severity get() = Severity.ERROR
    /** The deepest cause is usually the real reason. */
    val rootCause: ThrowableInfo get() = causes.lastOrNull() ?: error
}

data class LifecycleEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    /** "MainActivity", "MainActivity › HomeFragment" or "App". */
    val component: String,
    val event: String,
    /** Time spent inside the callback, -1 when unknown. */
    val durationMs: Long = -1,
) : PulseEntry() {
    override val kind get() = Kind.LIFECYCLE
    override val severity get() = if (durationMs >= 200) Severity.WARN else Severity.DEBUG
}

data class ScreenEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    val name: String,
    val isFragment: Boolean,
    val host: String? = null,
) : PulseEntry() {
    override val kind get() = Kind.SCREEN
}

data class TapEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    val screen: String,
    val viewId: String?,
    val viewClass: String,
    val label: String?,
    val handler: String?,
    val x: Int,
    val y: Int,
) : PulseEntry() {
    override val kind get() = Kind.TAP
    val title: String get() = label?.let { "\"$it\"" } ?: viewId?.let { "#$it" } ?: viewClass
}

data class NetworkEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    val method: String,
    val url: String,
    /** HTTP status, -1 when the call failed before a response. */
    val code: Int,
    val durationMs: Long,
    val requestBytes: Long = -1,
    val responseBytes: Long = -1,
    val requestHeaders: Map<String, String> = emptyMap(),
    val responseHeaders: Map<String, String> = emptyMap(),
    val requestBody: String? = null,
    val responseBody: String? = null,
    val contentType: String? = null,
    val error: String? = null,
) : PulseEntry() {
    override val kind get() = Kind.NETWORK
    override val severity get() = when {
        error != null || code >= 500 || code < 0 -> Severity.ERROR
        code >= 400 -> Severity.WARN
        else -> Severity.INFO
    }
    val failed: Boolean get() = error != null || code < 0 || code >= 400
    val path: String get() = url.substringAfter("://").let { s ->
        val i = s.indexOf('/')
        if (i < 0) "/" else s.substring(i).substringBefore('?').ifEmpty { "/" }
    }
    val host: String get() = url.substringAfter("://").substringBefore('/').substringBefore('?')
}

data class AnrEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    val blockedMs: Long,
    /** true = reached the ANR threshold, false = a shorter main-thread freeze. */
    val severe: Boolean,
    val mainStack: List<String>,
) : PulseEntry() {
    override val kind get() = Kind.ANR
    override val severity get() = if (severe) Severity.ERROR else Severity.WARN
}

data class StageEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    val name: String,
) : PulseEntry() {
    override val kind get() = Kind.STAGE
}

data class EventEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    val name: String,
    val props: Map<String, String>,
) : PulseEntry() {
    override val kind get() = Kind.EVENT
}

/** Why the previous process died (API 30+ ApplicationExitInfo). */
data class ExitEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    val reason: String,
    val description: String?,
    val exitTime: Long,
    val important: Boolean,
) : PulseEntry() {
    override val kind get() = Kind.EXIT
    override val severity get() = if (important) Severity.ERROR else Severity.INFO
}

/** One function call (and what it called) captured by PulseTrace. */
class CallNode(
    val name: String,
    val startMs: Long,
    var durUs: Long = 0,
    var count: Int = 1,
    val children: MutableList<CallNode> = ArrayList(2),
    var dropped: Int = 0,
) {
    val durMs: Double get() = durUs / 1000.0
    fun selfAndDescendants(): Sequence<CallNode> = sequence {
        yield(this@CallNode)
        children.forEach { yieldAll(it.selfAndDescendants()) }
    }
}

data class TraceEntry(
    override val id: Long,
    override val time: Long,
    override val thread: String,
    val root: CallNode,
    val mainThread: Boolean,
) : PulseEntry() {
    override val kind get() = Kind.TRACE
    override val severity get() = when {
        mainThread && root.durUs >= 100_000 -> Severity.WARN
        else -> Severity.DEBUG
    }
}
