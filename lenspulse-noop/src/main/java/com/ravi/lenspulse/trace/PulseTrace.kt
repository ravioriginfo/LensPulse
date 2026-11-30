@file:Suppress("UNUSED_PARAMETER", "unused")

package com.ravi.lenspulse.trace

/**
 * Safety net: code traced by the plugin calls these. With the switch off nothing is traced, but a
 * prebuilt module that was traced earlier must still find the class.
 */
object PulseTrace {
    @JvmStatic
    var active: Boolean = false
        private set // real one is `internal set`: no public setter in either

    @JvmStatic
    fun enter(owner: String, method: String) {}

    @JvmStatic
    fun exit(owner: String, method: String) {}
}
