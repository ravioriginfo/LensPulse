package com.ravi.lenspulse.core

import android.util.Log
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.Session
import com.ravi.lenspulse.model.Severity
import java.io.BufferedWriter
import java.io.FileWriter
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Appends entries of the live session to disk in batches (every 500 ms) on one background thread.
 * [flushNow] is synchronous so the crash handler can persist everything before the process dies.
 */
class SessionWriter(
    private val repo: SessionRepository,
    initial: Session,
) {
    private val queue = ConcurrentLinkedQueue<PulseEntry>()
    private val lock = Any()
    private var session = initial
    private var writer: BufferedWriter? = null
    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "LensPulse-io").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }

    val current: Session get() = session

    init {
        runCatching { repo.writeMeta(session) }
        executor.scheduleWithFixedDelay({ flushNow() }, 500, 500, TimeUnit.MILLISECONDS)
    }

    fun enqueue(e: PulseEntry) {
        queue.add(e)
    }

    fun flushNow() {
        synchronized(lock) {
            if (queue.isEmpty()) return
            try {
                val w = writer ?: BufferedWriter(FileWriter(repo.entriesFile(session.id), true)).also { writer = it }
                var s = session
                while (true) {
                    val e = queue.poll() ?: break
                    w.write(EntryJson.toJson(e).toString())
                    w.newLine()
                    s = s.copy(
                        lastTime = maxOf(s.lastTime, e.time),
                        entryCount = s.entryCount + 1,
                        errorCount = s.errorCount + if (e.severity == Severity.ERROR) 1 else 0,
                        crashed = s.crashed || e is CrashEntry,
                        crashTitle = if (e is CrashEntry) e.rootCause.type.substringAfterLast('.') +
                            (e.rootCause.message?.let { ": $it" } ?: "") else s.crashTitle,
                    )
                }
                w.flush()
                session = s
                repo.writeMeta(s)
            } catch (t: Throwable) {
                Log.w(TAG, "write failed", t)
            }
        }
    }

    fun clearFile() {
        synchronized(lock) {
            queue.clear()
            runCatching { writer?.close() }
            writer = null
            repo.entriesFile(session.id).delete()
            session = session.copy(entryCount = 0, errorCount = 0, crashed = false, crashTitle = null)
            runCatching { repo.writeMeta(session) }
        }
    }

    companion object {
        const val TAG = "LensPulse"
    }
}
