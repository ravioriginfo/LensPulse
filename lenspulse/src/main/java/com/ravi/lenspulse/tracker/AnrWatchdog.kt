package com.ravi.lenspulse.tracker

import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.AnrEntry

/**
 * Posts a tick to the main thread every 250 ms. If a tick is not handled within the freeze
 * threshold the main stack is sampled; at the ANR threshold an ANR entry is recorded immediately
 * (the system may kill us right after), otherwise a shorter freeze is recorded once it ends.
 */
class AnrWatchdog(private val rt: LensPulseRuntime) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile
    private var running = false
    private var thread: Thread? = null
    @Volatile
    private var ackAt = 0L

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "LensPulse-anr").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        val freeze = rt.config.freezeThresholdMs
        val anr = rt.config.anrThresholdMs
        while (running) {
            val postedAt = SystemClock.uptimeMillis()
            ackAt = 0L
            main.post { ackAt = SystemClock.uptimeMillis() }
            var stack: List<String>? = null
            var reportedSevere = false
            try {
                Thread.sleep(TICK)
                while (running && ackAt == 0L) {
                    val blocked = SystemClock.uptimeMillis() - postedAt
                    if (blocked >= freeze && stack == null) stack = mainStack()
                    if (blocked >= anr && !reportedSevere) {
                        reportedSevere = true
                        if (!Debug.isDebuggerConnected()) {
                            record(blocked, true, mainStack())
                            rt.writer.flushNow()
                        }
                    }
                    Thread.sleep(TICK / 2)
                }
            } catch (_: InterruptedException) {
                return
            }
            val blocked = (if (ackAt == 0L) SystemClock.uptimeMillis() else ackAt) - postedAt
            if (!reportedSevere && blocked >= freeze && stack != null && !Debug.isDebuggerConnected()) {
                record(blocked, false, stack)
            }
        }
    }

    private fun record(blockedMs: Long, severe: Boolean, stack: List<String>) {
        rt.record { id, now, _ -> AnrEntry(id, now - blockedMs, "main", blockedMs, severe, stack) }
    }

    private fun mainStack(): List<String> =
        Looper.getMainLooper().thread.stackTrace.take(60).map { it.toString() }

    private companion object {
        const val TICK = 250L
    }
}
