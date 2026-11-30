package com.ravi.lenspulse.tracker

import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.ThrowableInfo
import com.ravi.lenspulse.trace.PulseTrace

/**
 * Chains into the default uncaught-exception handler: records the crash, flushes the session to
 * disk synchronously, then hands over to the previous handler (Crashlytics etc. keep working).
 */
class CrashTracker(private val rt: LensPulseRuntime) {
    @Volatile
    private var installed = false

    fun install() {
        if (installed) return
        installed = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (rt.enabled) {
                    PulseTrace.flushIdle(force = true)
                    rt.store.add(
                        CrashEntry(
                            rt.store.nextId(), System.currentTimeMillis(),
                            if (thread === android.os.Looper.getMainLooper().thread) "main" else thread.name,
                            info(error), causes(error),
                        )
                    )
                    rt.writer.flushNow()
                }
            } catch (_: Throwable) {
                // Never make a crash worse.
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    companion object {
        private const val MAX_FRAMES = 120

        fun info(t: Throwable) = ThrowableInfo(
            type = t.javaClass.name,
            message = t.message,
            frames = t.stackTrace.take(MAX_FRAMES).map { it.toString() },
        )

        fun causes(t: Throwable): List<ThrowableInfo> {
            val out = ArrayList<ThrowableInfo>()
            var c = t.cause
            val seen = HashSet<Throwable>().apply { add(t) }
            while (c != null && seen.add(c) && out.size < 8) {
                out.add(info(c))
                c = c.cause
            }
            return out
        }
    }
}
