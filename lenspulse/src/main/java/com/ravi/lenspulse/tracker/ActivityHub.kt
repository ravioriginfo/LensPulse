package com.ravi.lenspulse.tracker

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.LifecycleEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.ui.LensPulseActivity
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * One ActivityLifecycleCallbacks for everything that needs activities: lifecycle + screen
 * recording, fragment callbacks, tap capture (Window.Callback wrapping), the bubble and shake.
 */
class ActivityHub(private val rt: LensPulseRuntime) : Application.ActivityLifecycleCallbacks {

    private val preTimes = WeakHashMap<Activity, Long>()
    private val fragmentCallbacks = WeakHashMap<FragmentActivity, FragmentManager.FragmentLifecycleCallbacks>()
    private var resumed: WeakReference<Activity>? = null
    private val shake = ShakeDetector(rt.app) {
        rt.setEnabled(!rt.enabled)
        android.widget.Toast.makeText(rt.app, if (rt.enabled) "LensPulse on" else "LensPulse off",
            android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Simple name of the activity (and top fragment) the user is looking at. */
    @Volatile
    var currentScreen: String = "App"
        private set

    val resumedActivity: Activity? get() = resumed?.get()

    fun register() {
        rt.app.registerActivityLifecycleCallbacks(this)
        if (rt.config.lifecycle) {
            runCatching {
                ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) = app("Foreground")
                    override fun onStop(owner: LifecycleOwner) = app("Background")
                })
            }
        }
    }

    private fun isTool(a: Activity) = a is LensPulseActivity

    private fun recordable() = rt.enabled && rt.config.lifecycle && !rt.toolVisible

    private fun name(a: Activity) = a.javaClass.simpleName

    private fun app(event: String) {
        if (recordable()) rt.record { id, now, th -> LifecycleEntry(id, now, th, "App", event) }
    }

    private fun lifecycle(a: Activity, event: String, durationMs: Long = -1) {
        if (isTool(a) || !recordable()) return
        rt.record { id, now, th -> LifecycleEntry(id, now, th, name(a), event, durationMs) }
    }

    private fun pre(a: Activity) {
        preTimes[a] = SystemClock.elapsedRealtime()
    }

    private fun post(a: Activity, event: String) {
        val start = preTimes.remove(a) ?: return
        lifecycle(a, event, SystemClock.elapsedRealtime() - start)
    }

    // --- API 29+: measure how long each callback took --------------------------------------------
    override fun onActivityPreCreated(a: Activity, s: Bundle?) {
        pre(a)
        enterScreen(a)
    }

    /** A screen starts when it starts being built, so its onCreate work belongs to it. */
    private fun enterScreen(a: Activity) {
        if (isTool(a)) return
        val screen = name(a)
        if (currentScreen.substringBefore(" › ") != screen && recordable()) {
            rt.record { id, now, th -> ScreenEntry(id, now, th, screen, false) }
        }
        currentScreen = screen
    }
    override fun onActivityPostCreated(a: Activity, s: Bundle?) = post(a, "onCreate")
    override fun onActivityPreStarted(a: Activity) = pre(a)
    override fun onActivityPostStarted(a: Activity) = post(a, "onStart")
    override fun onActivityPreResumed(a: Activity) = pre(a)
    override fun onActivityPostResumed(a: Activity) = post(a, "onResume")

    override fun onActivityCreated(a: Activity, savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT < 29) {
            lifecycle(a, "onCreate")
            enterScreen(a)
        }
        if (isTool(a)) return
        if (rt.config.taps) TouchTracker.wrap(rt, a)
        if (a is FragmentActivity && rt.config.lifecycle) registerFragments(a)
    }

    override fun onActivityStarted(a: Activity) {
        if (Build.VERSION.SDK_INT < 29) lifecycle(a, "onStart")
    }

    override fun onActivityResumed(a: Activity) {
        if (isTool(a)) {
            rt.toolVisible = true
            return
        }
        rt.toolVisible = false
        if (Build.VERSION.SDK_INT < 29) lifecycle(a, "onResume")
        resumed = WeakReference(a)
        if (rt.config.taps) TouchTracker.wrap(rt, a)
        val screen = name(a)
        // Coming back to an existing screen (Back): a new chapter starts here.
        if (currentScreen.substringBefore(" › ") != screen && recordable()) {
            rt.record { id, now, th -> ScreenEntry(id, now, th, screen, false) }
        }
        currentScreen = topFragment(a)?.let { "$screen › $it" } ?: screen
        rt.bubble.attach(a)
        if (rt.config.shakeToToggle) shake.start()
    }

    override fun onActivityPaused(a: Activity) {
        if (isTool(a)) return
        lifecycle(a, "onPause")
        rt.bubble.detach(a)
        if (resumed?.get() === a) resumed = null
        shake.stop()
    }

    override fun onActivityStopped(a: Activity) {
        if (isTool(a)) {
            rt.toolVisible = false
            return
        }
        lifecycle(a, "onStop")
    }

    override fun onActivitySaveInstanceState(a: Activity, outState: Bundle) {}

    override fun onActivityDestroyed(a: Activity) {
        if (isTool(a)) return
        lifecycle(a, if (a.isChangingConfigurations) "onDestroy (config change)" else "onDestroy")
        (a as? FragmentActivity)?.let { fa ->
            fragmentCallbacks.remove(fa)?.let { fa.supportFragmentManager.unregisterFragmentLifecycleCallbacks(it) }
        }
    }

    private fun topFragment(a: Activity): String? {
        val fa = a as? FragmentActivity ?: return null
        return runCatching {
            fa.supportFragmentManager.fragments.lastOrNull { it.isVisible && it.view != null }?.let(::fragmentName)
        }.getOrNull()
    }

    private fun fragmentName(f: Fragment): String {
        val child = runCatching {
            f.childFragmentManager.fragments.lastOrNull { it.isVisible && it.view != null }
        }.getOrNull()
        // NavHostFragment & friends are containers: show what they host.
        return if (child != null) fragmentName(child) else f.javaClass.simpleName
    }

    private fun registerFragments(a: FragmentActivity) {
        if (fragmentCallbacks.containsKey(a)) return
        val host = name(a)
        val cb = object : FragmentManager.FragmentLifecycleCallbacks() {
            private val created = WeakHashMap<Fragment, Long>()

            fun rec(f: Fragment, event: String, durationMs: Long = -1) {
                if (!recordable()) return
                val comp = "$host › ${f.javaClass.simpleName}"
                rt.record { id, now, th -> LifecycleEntry(id, now, th, comp, event, durationMs) }
            }

            override fun onFragmentPreCreated(fm: FragmentManager, f: Fragment, s: Bundle?) {
                created[f] = SystemClock.elapsedRealtime()
            }

            override fun onFragmentCreated(fm: FragmentManager, f: Fragment, s: Bundle?) {
                rec(f, "onCreate", created.remove(f)?.let { SystemClock.elapsedRealtime() - it } ?: -1)
            }

            override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, s: Bundle?) =
                rec(f, "onViewCreated")

            override fun onFragmentResumed(fm: FragmentManager, f: Fragment) {
                if (f.view == null) return
                rec(f, "onResume")
                // Only leaf fragments are "screens"; containers just host them.
                val hasVisibleChild = runCatching {
                    f.childFragmentManager.fragments.any { it.isResumed && it.view != null }
                }.getOrDefault(false)
                if (hasVisibleChild) return
                val name = f.javaClass.simpleName
                currentScreen = "$host › $name"
                if (recordable()) rt.record { id, now, th -> ScreenEntry(id, now, th, name, true, host) }
            }

            override fun onFragmentPaused(fm: FragmentManager, f: Fragment) = rec(f, "onPause")
            override fun onFragmentViewDestroyed(fm: FragmentManager, f: Fragment) = rec(f, "onDestroyView")
        }
        a.supportFragmentManager.registerFragmentLifecycleCallbacks(cb, true)
        fragmentCallbacks[a] = cb
    }
}
