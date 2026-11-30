package com.ravi.lenspulse.model

data class Session(
    val id: String,
    val startTime: Long,
    val lastTime: Long,
    val appVersion: String,
    val device: String,
    val os: String,
    val entryCount: Int,
    val errorCount: Int,
    val crashed: Boolean,
    val crashTitle: String?,
) {
    val durationMs: Long get() = (lastTime - startTime).coerceAtLeast(0)
}

/** Live counters for the bubble and the Insights header. */
data class Health(
    val crashes: Int = 0,
    val anrs: Int = 0,
    val errors: Int = 0,
    val warnings: Int = 0,
    val httpFailures: Int = 0,
) {
    val issues: Int get() = crashes + anrs + errors + httpFailures
    val level: Severity get() = when {
        crashes > 0 -> Severity.ERROR
        anrs > 0 || errors > 0 || httpFailures > 0 -> Severity.WARN
        else -> Severity.INFO
    }
}
