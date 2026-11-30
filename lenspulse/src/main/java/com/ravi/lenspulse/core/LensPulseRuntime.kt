package com.ravi.lenspulse.core

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Looper
import com.ravi.lenspulse.LensPulseAvailability
import com.ravi.lenspulse.LensPulseConfig
import com.ravi.lenspulse.model.EventEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.Session
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.model.TraceEntry
import com.ravi.lenspulse.trace.PulseTrace
import com.ravi.lenspulse.tracker.ActivityHub
import com.ravi.lenspulse.tracker.AnrWatchdog
import com.ravi.lenspulse.tracker.CrashTracker
import com.ravi.lenspulse.tracker.ExitReasonTracker
import com.ravi.lenspulse.tracker.LogcatTracker
import com.ravi.lenspulse.ui.bubble.BubbleController
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Owns every moving part. Exists only when the build is allowed to run LensPulse. */
class LensPulseRuntime(val app: Application, val config: LensPulseConfig) {

    private val prefs = app.getSharedPreferences("lenspulse", Context.MODE_PRIVATE)
    val appPackages: List<String> = config.appPackages.ifEmpty { listOf(app.packageName) }

    val repo = SessionRepository(File(app.filesDir, "lenspulse/sessions"))
    val store = PulseStore(config.maxEntries)
    val session: Session = newSession()
    val writer = SessionWriter(repo, session)

    /** Most recent previous session, if it ended in a crash (shown as a card + red bubble). */
    val previousCrash: Session? = repo.list().firstOrNull { it.id != session.id }?.takeIf { it.crashed }

    @Volatile
    // Installed only when the master switch is on, so capture starts on unless the config says otherwise.
    var enabled: Boolean = prefs.getBoolean(KEY_ENABLED, config.enabledByDefault ?: true)
        private set

    /** Tab / past session / panel height, kept while the panel is re-created across activities. */
    val panelState = com.ravi.lenspulse.ui.PanelState()

    /** Set once the developer opened LensPulse: the bubble stops flagging the previous crash. */
    @Volatile
    var previousCrashSeen = false

    /** True while LensPulse's own screen is in front: host lifecycle noise is not recorded then. */
    @Volatile
    var toolVisible = false

    private val ticker = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "LensPulse-tick").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private var traceFlush: ScheduledFuture<*>? = null

    private val crash = CrashTracker(this)
    private val logcat = LogcatTracker(this)
    private val anr = AnrWatchdog(this)
    val hub = ActivityHub(this)
    val bubble = BubbleController(this)
    private var trackersRunning = false
    private var exitReasonsRead = false

    fun start() {
        store.setListener { writer.enqueue(it) }
        PulseTrace.maxDepth = config.traceDepth
        PulseTrace.sink = { root, thread, main ->
            if (enabled) {
                store.add(TraceEntry(store.nextId(), root.startMs, thread, root, main))
            }
        }
        if (config.crashes) crash.install()
        hub.register()
        ticker.execute { runCatching { repo.prune(config.keepSessions, session.id) } }
        if (enabled) startTrackers()
    }

    fun setEnabled(value: Boolean) {
        if (value == enabled) return
        enabled = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
        if (value) startTrackers() else stopTrackers()
        bubble.refresh()
    }

    @Synchronized
    private fun startTrackers() {
        if (trackersRunning) return
        trackersRunning = true
        if (config.logcat) logcat.start()
        if (config.anr) anr.start()
        if (config.codeFlow) {
            PulseTrace.active = true
            traceFlush = ticker.scheduleWithFixedDelay({ PulseTrace.flushIdle() }, 300, 300, TimeUnit.MILLISECONDS)
        }
        if (config.exitReasons && !exitReasonsRead) {
            exitReasonsRead = true
            ticker.execute { ExitReasonTracker(this, prefs).readPrevious() }
        }
    }

    @Synchronized
    private fun stopTrackers() {
        if (!trackersRunning) return
        trackersRunning = false
        logcat.stop()
        anr.stop()
        PulseTrace.active = false
        traceFlush?.cancel(false)
        PulseTrace.flushIdle(force = true)
        PulseTrace.reset()
    }

    /** Builds and stores an entry with a fresh id, the current time and thread. */
    inline fun record(build: (id: Long, now: Long, thread: String) -> PulseEntry) {
        if (!enabled) return
        store.add(build(store.nextId(), System.currentTimeMillis(), currentThreadName()))
    }

    fun recordStage(name: String) = record { id, now, th -> StageEntry(id, now, th, name) }

    fun recordEvent(name: String, props: Map<String, Any?>) = record { id, now, th ->
        EventEntry(id, now, th, name, props.mapValues { (_, v) -> v.toString() })
    }

    fun clearLive() {
        store.clear()
        ticker.execute { writer.clearFile() }
    }

    fun isAppFrame(frame: String): Boolean = com.ravi.lenspulse.insights.StackFrames.isApp(frame, appPackages)

    fun runInBackground(block: () -> Unit) {
        ticker.execute { runCatching(block) }
    }

    private fun newSession(): Session {
        val now = System.currentTimeMillis()
        val id = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now)) + "-" + android.os.Process.myPid()
        val version = runCatching {
            val pi = app.packageManager.getPackageInfo(app.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
            "${pi.versionName} ($code)"
        }.getOrDefault("?")
        return Session(
            id = id,
            startTime = now,
            lastTime = now,
            appVersion = version,
            device = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            os = "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}",
            entryCount = 0,
            errorCount = 0,
            crashed = false,
            crashTitle = null,
        )
    }

    companion object {
        private const val KEY_ENABLED = "enabled"

        /** The app's switch passed to install() decides for every build; NEVER still turns it off. */
        fun decideAvailable(a: LensPulseAvailability, enabled: Boolean) =
            enabled && a != LensPulseAvailability.NEVER

        fun currentThreadName(): String {
            val t = Thread.currentThread()
            return if (t === Looper.getMainLooper().thread) "main" else t.name
        }
    }
}
