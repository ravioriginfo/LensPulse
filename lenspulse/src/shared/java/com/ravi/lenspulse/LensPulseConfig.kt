package com.ravi.lenspulse

import android.util.Log

/** Code-level override. NEVER turns LensPulse off; DEBUG_ONLY and ALWAYS defer to the switch passed to install(). */
enum class LensPulseAvailability { DEBUG_ONLY, ALWAYS, NEVER }

/** Forces a method into the code-flow trace even if the Gradle plugin's rules would skip it. */
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION)
annotation class LensTrace

class LensPulseConfig private constructor(b: Builder) {
    val availability = b.availability
    /** null = capture starts on (the app switch passed to install() already gates it). */
    val enabledByDefault: Boolean? = b.enabledByDefault
    val logcat = b.logcat
    val logcatMinLevel = b.logcatMinLevel
    val crashes = b.crashes
    val lifecycle = b.lifecycle
    val taps = b.taps
    val anr = b.anr
    val anrThresholdMs = b.anrThresholdMs
    val freezeThresholdMs = b.freezeThresholdMs
    val exitReasons = b.exitReasons
    val codeFlow = b.codeFlow
    val traceDepth = b.traceDepth
    val maxEntries = b.maxEntries
    val keepSessions = b.keepSessions
    val shakeToToggle = b.shakeToToggle
    val showBubble = b.showBubble
    /** Package prefixes whose stack frames are highlighted as "your code". Default: the app package. */
    val appPackages: List<String> = b.appPackages

    class Builder {
        internal var availability = LensPulseAvailability.DEBUG_ONLY
        internal var enabledByDefault: Boolean? = null
        internal var logcat = true
        internal var logcatMinLevel = Log.DEBUG
        internal var crashes = true
        internal var lifecycle = true
        internal var taps = true
        internal var anr = true
        internal var anrThresholdMs = 5_000L
        internal var freezeThresholdMs = 1_000L
        internal var exitReasons = true
        internal var codeFlow = true
        internal var traceDepth = 6
        internal var maxEntries = 5_000
        internal var keepSessions = 10
        internal var shakeToToggle = false
        internal var showBubble = true
        internal var appPackages: List<String> = emptyList()

        fun availability(a: LensPulseAvailability) = apply { availability = a }
        fun enabledByDefault(enabled: Boolean) = apply { enabledByDefault = enabled }
        fun logcat(enabled: Boolean) = apply { logcat = enabled }
        /** android.util.Log priority, e.g. Log.DEBUG. */
        fun logcatMinLevel(level: Int) = apply { logcatMinLevel = level.coerceIn(Log.VERBOSE, Log.ASSERT) }
        fun crashes(enabled: Boolean) = apply { crashes = enabled }
        fun lifecycle(enabled: Boolean) = apply { lifecycle = enabled }
        fun taps(enabled: Boolean) = apply { taps = enabled }
        fun anr(enabled: Boolean) = apply { anr = enabled }
        fun anrThresholdMs(ms: Long) = apply { anrThresholdMs = ms.coerceAtLeast(1_000) }
        fun freezeThresholdMs(ms: Long) = apply { freezeThresholdMs = ms.coerceAtLeast(200) }
        fun exitReasons(enabled: Boolean) = apply { exitReasons = enabled }
        fun codeFlow(enabled: Boolean) = apply { codeFlow = enabled }
        fun traceDepth(depth: Int) = apply { traceDepth = depth.coerceIn(1, 16) }
        fun maxEntries(n: Int) = apply { maxEntries = n.coerceIn(200, 50_000) }
        fun keepSessions(n: Int) = apply { keepSessions = n.coerceIn(1, 50) }
        fun shakeToToggle(enabled: Boolean) = apply { shakeToToggle = enabled }
        fun showBubble(enabled: Boolean) = apply { showBubble = enabled }
        fun appPackages(vararg prefixes: String) = apply { appPackages = prefixes.toList() }
        fun build() = LensPulseConfig(this)
    }
}
