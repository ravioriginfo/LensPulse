package com.ravi.lenspulse.tracker

import android.os.Process
import android.os.SystemClock
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.LogEntry
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale

/**
 * Streams this process's own logcat (no READ_LOGS needed) starting at process start, so logs
 * written before LensPulse was installed are included. Multi-line messages are merged.
 */
class LogcatTracker(private val rt: LensPulseRuntime) {
    @Volatile
    private var running = false
    private var thread: Thread? = null
    @Volatile
    private var process: java.lang.Process? = null
    /** Epoch millis of the last line seen, used to resume without duplicates after a restart. */
    @Volatile
    private var lastSeen = processStartWallMs()

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "LensPulse-logcat").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }
    }

    fun stop() {
        running = false
        runCatching { process?.destroy() }
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        var backoff = 500L
        while (running) {
            try {
                read()
                backoff = 500L
            } catch (_: InterruptedException) {
                return
            } catch (_: Throwable) {
                // fall through to retry
            }
            if (!running) return
            try {
                Thread.sleep(backoff)
            } catch (_: InterruptedException) {
                return
            }
            backoff = (backoff * 2).coerceAtMost(10_000)
        }
    }

    private fun read() {
        val level = "??VDIWEF".getOrElse(rt.config.logcatMinLevel) { 'D' }
        val since = String.format(Locale.US, "%d.%03d", lastSeen / 1000, lastSeen % 1000)
        val cmd = listOf(
            "logcat", "-v", "threadtime", "-v", "epoch", "-v", "printable",
            "--pid=${Process.myPid()}", "-T", since, "*:$level",
        )
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        process = p
        val reader = BufferedReader(InputStreamReader(p.inputStream), 16 * 1024)
        var pending: LogcatLine? = null
        try {
            while (running) {
                val raw = reader.readLine() ?: break
                val line = LogcatParser.parse(raw)
                if (line == null) {
                    // Continuation without a header (rare with threadtime): append.
                    pending = pending?.copy(message = pending.message + "\n" + raw)
                } else if (pending != null && pending.sameHeader(line)) {
                    pending = pending.copy(message = pending.message + "\n" + line.message)
                } else {
                    pending?.let(::emit)
                    pending = line
                }
                if (!reader.ready()) {
                    pending?.let(::emit)
                    pending = null
                }
            }
        } finally {
            pending?.let(::emit)
            runCatching { p.destroy() }
        }
    }

    private fun emit(l: LogcatLine) {
        // Older than the resume point: a duplicate replayed by -T after a restart.
        if (l.time < lastSeen) return
        if (l.time > lastSeen) lastSeen = l.time
        if (l.tag in IGNORED_TAGS) return
        val tid = l.tid
        val thread = if (tid == Process.myPid()) "main" else "tid $tid"
        rt.record { id, _, _ -> LogEntry(id, l.time, thread, l.level, l.tag, l.message) }
    }

    companion object {
        private val IGNORED_TAGS = setOf("LensPulse")

        fun processStartWallMs(): Long {
            val sinceStart = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
            return System.currentTimeMillis() - sinceStart.coerceAtLeast(0)
        }
    }
}

data class LogcatLine(
    val time: Long,
    val pid: Int,
    val tid: Int,
    val level: Int,
    val tag: String,
    val message: String,
) {
    fun sameHeader(o: LogcatLine) = time == o.time && tid == o.tid && level == o.level && tag == o.tag
}

/** Parses `logcat -v threadtime -v epoch` lines: `1764481676.123  1234  5678 D Tag: message`. */
object LogcatParser {
    private val EPOCH = Regex("""^\s*(\d+)\.(\d{3})\d*\s+(\d+)\s+(\d+)\s+([VDIWEFA])\s+(.*?)\s*: ?(.*)$""")
    private val THREADTIME = Regex("""^(\d\d)-(\d\d)\s+(\d\d):(\d\d):(\d\d)\.(\d{3})\s+(\d+)\s+(\d+)\s+([VDIWEFA])\s+(.*?)\s*: ?(.*)$""")

    fun parse(line: String): LogcatLine? {
        EPOCH.matchEntire(line)?.let { m ->
            val g = m.groupValues
            return LogcatLine(
                time = g[1].toLong() * 1000 + g[2].toLong(),
                pid = g[3].toInt(), tid = g[4].toInt(),
                level = levelOf(g[5][0]), tag = g[6].trim(), message = g[7],
            )
        }
        THREADTIME.matchEntire(line)?.let { m ->
            val g = m.groupValues
            val cal = java.util.Calendar.getInstance()
            cal.set(java.util.Calendar.MONTH, g[1].toInt() - 1)
            cal.set(java.util.Calendar.DAY_OF_MONTH, g[2].toInt())
            cal.set(java.util.Calendar.HOUR_OF_DAY, g[3].toInt())
            cal.set(java.util.Calendar.MINUTE, g[4].toInt())
            cal.set(java.util.Calendar.SECOND, g[5].toInt())
            cal.set(java.util.Calendar.MILLISECOND, g[6].toInt())
            return LogcatLine(
                time = cal.timeInMillis, pid = g[7].toInt(), tid = g[8].toInt(),
                level = levelOf(g[9][0]), tag = g[10].trim(), message = g[11],
            )
        }
        return null
    }

    fun levelOf(c: Char): Int = when (c) {
        'V' -> 2; 'D' -> 3; 'I' -> 4; 'W' -> 5; 'E' -> 6; 'F', 'A' -> 7; else -> 4
    }
}
