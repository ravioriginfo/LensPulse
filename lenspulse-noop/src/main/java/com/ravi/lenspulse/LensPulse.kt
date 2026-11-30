@file:Suppress("UNUSED_PARAMETER", "unused")

package com.ravi.lenspulse

import android.app.Application
import android.content.Context

/**
 * No-op LensPulse: same API as the real library, every call does nothing. Swapped in by the
 * Gradle plugin when the app's `ENABLE_CODE_LENSPULSE` is false. Keep in sync with
 * lenspulse/src/main/java/com/ravi/lenspulse/LensPulse.kt.
 */
object LensPulse {

    @JvmStatic
    @JvmOverloads
    fun install(app: Application, enabled: Boolean, config: LensPulseConfig = LensPulseConfig.Builder().build()) {}

    @JvmStatic
    fun isAvailable(): Boolean = false

    @JvmStatic
    fun isEnabled(): Boolean = false

    @JvmStatic
    fun setEnabled(context: Context, enabled: Boolean) {}

    @JvmStatic
    fun stage(name: String) {}

    @JvmStatic
    @JvmOverloads
    fun event(name: String, props: Map<String, Any?> = emptyMap()) {}

    @JvmStatic
    fun <T> trace(name: String, block: () -> T): T = block()

    @JvmStatic
    @JvmOverloads
    fun recordNetwork(
        method: String,
        url: String,
        code: Int,
        durationMs: Long,
        requestBytes: Long = -1,
        responseBytes: Long = -1,
        requestHeaders: Map<String, String> = emptyMap(),
        responseHeaders: Map<String, String> = emptyMap(),
        requestBody: String? = null,
        responseBody: String? = null,
        contentType: String? = null,
        error: String? = null,
    ) {}

    @JvmStatic
    fun open(context: Context) {}

    @JvmStatic
    fun showBubble() {}

    @JvmStatic
    fun hideBubble() {}
}
