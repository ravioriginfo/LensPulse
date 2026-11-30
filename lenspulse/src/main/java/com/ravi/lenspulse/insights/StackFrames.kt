package com.ravi.lenspulse.insights

/** Splits a stack trace into "your code" frames and folded runs of framework frames. */
object StackFrames {

    sealed class Item {
        data class App(val frame: String) : Item()
        data class Framework(val frame: String) : Item()
        /** [count] consecutive framework frames, collapsed. */
        data class Folded(val frames: List<String>) : Item()
    }

    fun isApp(frame: String, appPackages: List<String>): Boolean {
        val f = frame.removePrefix("at ").trim()
        return appPackages.any { p -> f.startsWith("$p.") }
    }

    /**
     * App frames are kept; framework frames are folded, except the one directly above an app
     * frame (it explains how your code was reached, e.g. View.performClick) and the very first
     * frame (where it actually blew up).
     */
    fun group(frames: List<String>, appPackages: List<String>): List<Item> {
        val out = ArrayList<Item>()
        val run = ArrayList<String>()
        fun flushRun(keepLast: Boolean) {
            if (run.isEmpty()) return
            val kept = if (keepLast) run.removeAt(run.size - 1) else null
            when {
                run.size == 1 -> out.add(Item.Framework(run[0]))
                run.size > 1 -> out.add(Item.Folded(run.toList()))
            }
            kept?.let { out.add(Item.Framework(it)) }
            run.clear()
        }
        frames.forEachIndexed { i, f ->
            when {
                isApp(f, appPackages) -> {
                    flushRun(keepLast = true)
                    out.add(Item.App(f))
                }
                i == 0 -> out.add(Item.Framework(f))
                else -> run.add(f)
            }
        }
        flushRun(keepLast = false)
        return out
    }

    /** First frame from the app: the best one-line answer to "where did it crash". */
    fun firstAppFrame(frames: List<String>, appPackages: List<String>): String? =
        frames.firstOrNull { isApp(it, appPackages) }

    /** `com.app.ui.MainActivity.onCreate(MainActivity.kt:42)` -> `MainActivity.onCreate:42`. */
    fun short(frame: String): String {
        val f = frame.removePrefix("at ").trim()
        val method = f.substringBefore('(')
        val parts = method.split('.')
        val cls = parts.getOrNull(parts.size - 2)?.substringBefore('$') ?: ""
        val fn = parts.lastOrNull() ?: f
        val line = f.substringAfter(':', "").substringBefore(')')
        val base = if (cls.isEmpty()) fn else "$cls.$fn"
        return if (line.isNotEmpty() && line.all(Char::isDigit)) "$base:$line" else base
    }
}
