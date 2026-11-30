package com.ravi.lenspulse.tracker

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.ExitEntry

/** Reads why previous processes died (ANR, native crash, low-memory kill...) on API 30+. */
class ExitReasonTracker(private val rt: LensPulseRuntime, private val prefs: SharedPreferences) {

    fun readPrevious() {
        if (Build.VERSION.SDK_INT < 30) return
        val am = rt.app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val lastSeen = prefs.getLong(KEY, 0L)
        val infos = runCatching { am.getHistoricalProcessExitReasons(rt.app.packageName, 0, 5) }
            .getOrNull().orEmpty()
            .filter { it.timestamp > lastSeen }
        if (infos.isEmpty()) return
        prefs.edit().putLong(KEY, infos.maxOf { it.timestamp }).apply()
        // Only the most recent one describes "the previous run"; older ones were seen elsewhere.
        val info = infos.maxByOrNull { it.timestamp } ?: return
        if (lastSeen == 0L && info.reason == ApplicationExitInfo.REASON_USER_REQUESTED) return
        val (label, important) = describe(info.reason)
        rt.record { id, now, th ->
            ExitEntry(id, now, th, label, info.description, info.timestamp, important)
        }
    }

    private fun describe(reason: Int): Pair<String, Boolean> = when (reason) {
        ApplicationExitInfo.REASON_ANR -> "ANR" to true
        ApplicationExitInfo.REASON_CRASH -> "Crash" to true
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash" to true
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Killed: low memory" to true
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Killed: excessive resource use" to true
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Initialization failure" to true
        ApplicationExitInfo.REASON_SIGNALED -> "Killed by signal" to false
        ApplicationExitInfo.REASON_EXIT_SELF -> "Exited itself" to false
        ApplicationExitInfo.REASON_USER_REQUESTED -> "Stopped by user" to false
        ApplicationExitInfo.REASON_USER_STOPPED -> "Force stopped" to false
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "Dependency died" to false
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "Permission changed" to false
        else -> "Exited" to false
    }

    private companion object {
        const val KEY = "last_exit_ts"
    }
}
