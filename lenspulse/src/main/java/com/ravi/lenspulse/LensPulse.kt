package com.ravi.lenspulse

import android.app.Application
import android.content.Context
import android.content.Intent
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.trace.PulseTrace
import com.ravi.lenspulse.ui.LensPulseActivity

/**
 * On-device developer lens: logcat, crashes, sessions, screens, taps, network, ANRs and code flow
 * in one timeline.
 *
 * ```
 * // In the app: the on/off switch, same for debug and release. Flip and rebuild.
 * object AppSwitch {
 *     const val ENABLE_CODE_LENSPULSE = true
 * }
 *
 * class App : Application() {
 *     override fun onCreate() {
 *         super.onCreate()
 *         LensPulse.install(this, AppSwitch.ENABLE_CODE_LENSPULSE)
 *     }
 * }
 * ```
 */
object LensPulse {

    @Volatile
    internal var runtime: LensPulseRuntime? = null
        private set

    /**
     * Call from Application.onCreate, as early as possible (crash capture starts here).
     *
     * @param enabled the app's own switch, usually a `const val` in an app-side object. `false`
     *   makes this a no-op in every build: nothing is captured and no bubble appears.
     */
    @JvmStatic
    @JvmOverloads
    fun install(app: Application, enabled: Boolean, config: LensPulseConfig = LensPulseConfig.Builder().build()) {
        if (runtime != null) return
        if (!LensPulseRuntime.decideAvailable(config.availability, enabled)) return
        runtime = LensPulseRuntime(app, config).also { it.start() }
    }

    /** True when this build may run LensPulse at all. */
    @JvmStatic
    fun isAvailable(): Boolean = runtime != null

    @JvmStatic
    fun isEnabled(): Boolean = runtime?.enabled == true

    /** Runtime switch. Persisted across launches. */
    @JvmStatic
    fun setEnabled(context: Context, enabled: Boolean) {
        runtime?.setEnabled(enabled)
    }

    /** Mark a milestone in the user's journey, e.g. "checkout_started". Shown as a section header. */
    @JvmStatic
    fun stage(name: String) {
        runtime?.recordStage(name)
    }

    /** Custom breadcrumb with optional properties. */
    @JvmStatic
    @JvmOverloads
    fun event(name: String, props: Map<String, Any?> = emptyMap()) {
        runtime?.recordEvent(name, props)
    }

    /** Manually trace a block when the Gradle plugin isn't applied (or skipped it). */
    @JvmStatic
    fun <T> trace(name: String, block: () -> T): T {
        if (!PulseTrace.active) return block()
        PulseTrace.enter("", name)
        try {
            return block()
        } finally {
            PulseTrace.exit("", name)
        }
    }

    /** Used by `lenspulse-okhttp`; can also be called by custom HTTP stacks. */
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
    ) {
        val rt = runtime ?: return
        if (!rt.enabled) return
        rt.record { id, now, thread ->
            NetworkEntry(id, now - durationMs, thread, method, url, code, durationMs, requestBytes, responseBytes,
                requestHeaders, responseHeaders, requestBody, responseBody, contentType, error)
        }
    }

    /** Opens the LensPulse screen. */
    @JvmStatic
    fun open(context: Context) {
        if (runtime == null) return
        context.startActivity(
            Intent(context, LensPulseActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    @JvmStatic
    fun showBubble() {
        runtime?.bubble?.setHidden(false)
    }

    @JvmStatic
    fun hideBubble() {
        runtime?.bubble?.setHidden(true)
    }
}
