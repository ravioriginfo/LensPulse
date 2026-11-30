package com.ravi.lenspulse.tracker

import android.app.Activity
import android.graphics.Rect
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.TextView
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.TapEntry
import kotlin.math.abs

/**
 * Wraps the activity's Window.Callback to see every touch before the view tree does. A short
 * down/up without movement is a tap; the deepest clickable view under the finger is recorded
 * (id, class, visible label, click handler when resolvable). EditText content is never recorded.
 */
object TouchTracker {

    fun wrap(rt: LensPulseRuntime, activity: Activity) {
        val window = activity.window ?: return
        val current = window.callback ?: return
        if (current is TapCallback) return
        window.callback = TapCallback(current, rt, activity)
    }

    private class TapCallback(
        private val delegate: Window.Callback,
        private val rt: LensPulseRuntime,
        activity: Activity,
    ) : Window.Callback by delegate {
        private val activityRef = java.lang.ref.WeakReference(activity)
        private val slop = ViewConfiguration.get(activity).scaledTouchSlop * 2
        private var downX = 0f
        private var downY = 0f
        private var downAt = 0L

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (rt.enabled && !rt.toolVisible) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX; downY = event.rawY; downAt = event.eventTime
                    }
                    MotionEvent.ACTION_UP -> {
                        val still = abs(event.rawX - downX) < slop && abs(event.rawY - downY) < slop
                        if (still && event.eventTime - downAt < 1_500) {
                            runCatching { recordTap(event.rawX.toInt(), event.rawY.toInt()) }
                        }
                    }
                }
            }
            return delegate.dispatchTouchEvent(event)
        }

        private fun recordTap(x: Int, y: Int) {
            val activity = activityRef.get() ?: return
            val root = activity.window?.decorView ?: return
            val hit = findTarget(root, x, y) ?: root
            val isCompose = hit.javaClass.name.contains("AndroidComposeView")
            val viewId = if (hit.id != View.NO_ID) {
                runCatching { hit.resources.getResourceEntryName(hit.id) }.getOrNull()
            } else null
            val label = if (isCompose) null else labelOf(hit)
            val handler = if (isCompose) null else ClickHandlers.describe(hit)
            val screen = rt.hub.currentScreen
            rt.record { id, now, th ->
                TapEntry(id, now, th, screen, viewId,
                    if (isCompose) "Compose" else hit.javaClass.simpleName.ifEmpty { hit.javaClass.name },
                    label, handler, x, y)
            }
        }
    }

    private val tmp = IntArray(2)
    private val rect = Rect()

    /** Deepest visible clickable view containing (x, y) in screen coordinates; falls back to deepest. */
    internal fun findTarget(root: View, x: Int, y: Int): View? {
        var clickable: View? = null
        var deepest: View? = null
        fun visit(v: View) {
            if (v.visibility != View.VISIBLE || v.alpha == 0f) return
            v.getLocationOnScreen(tmp)
            rect.set(tmp[0], tmp[1], tmp[0] + v.width, tmp[1] + v.height)
            if (!rect.contains(x, y)) return
            deepest = v
            if (v.isClickable || v.isLongClickable || v.hasOnClickListeners()) clickable = v
            if (v is ViewGroup) {
                // Children drawn last are on top: walk in reverse so the top-most wins ties.
                for (i in v.childCount - 1 downTo 0) {
                    val before = clickable
                    visit(v.getChildAt(i))
                    if (clickable !== before) break
                }
            }
        }
        visit(root)
        return clickable ?: deepest
    }

    private fun labelOf(v: View): String? {
        if (v is EditText) return v.hint?.toString()?.let { "[$it]" } ?: "[input]"
        if (v is TextView) {
            val password = v.inputType and InputType.TYPE_MASK_VARIATION in PASSWORD_VARIATIONS
            if (!password) v.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it.take(40) }
        }
        v.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { return it.take(40) }
        if (v is ViewGroup) firstText(v, 3)?.let { return it }
        return null
    }

    private fun firstText(g: ViewGroup, depth: Int): String? {
        if (depth == 0) return null
        for (i in 0 until g.childCount) {
            val c = g.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            if (c is TextView && c !is EditText) {
                c.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it.take(40) }
            }
            if (c is ViewGroup) firstText(c, depth - 1)?.let { return it }
        }
        return null
    }

    private val PASSWORD_VARIATIONS = setOf(
        InputType.TYPE_TEXT_VARIATION_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        InputType.TYPE_NUMBER_VARIATION_PASSWORD,
    )
}

/** Best-effort "which code handles this click" from the listener's class name. */
internal object ClickHandlers {
    @Volatile
    private var reflectionWorks = true

    fun describe(v: View): String? {
        if (!reflectionWorks || !v.hasOnClickListeners()) return null
        return try {
            val infoField = View::class.java.getDeclaredField("mListenerInfo").apply { isAccessible = true }
            val info = infoField.get(v) ?: return null
            val l = info.javaClass.getDeclaredField("mOnClickListener").apply { isAccessible = true }.get(info)
                ?: return null
            pretty(l.javaClass.name)
        } catch (_: Throwable) {
            reflectionWorks = false // hidden-API blocked: rely on code-flow traces instead
            null
        }
    }

    /** `com.app.MainActivity$$ExternalSyntheticLambda2` -> `MainActivity λ`, `MainActivity$onCreate$1` -> `MainActivity.onCreate λ`. */
    fun pretty(className: String): String {
        val simple = className.substringAfterLast('.')
        val parts = simple.split('$').filter { it.isNotEmpty() }
        val named = parts.filter { !it.all(Char::isDigit) && !it.startsWith("ExternalSynthetic") && !it.startsWith("Lambda") }
        val isLambda = named.size < parts.size
        val base = named.joinToString(".").ifEmpty { simple }
        return if (isLambda) "$base λ" else base
    }
}
