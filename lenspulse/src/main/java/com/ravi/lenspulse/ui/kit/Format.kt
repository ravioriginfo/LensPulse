package com.ravi.lenspulse.ui.kit

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Format {
    private val clock = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }
    private val dayTime = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())
    }
    private val hm = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("HH:mm", Locale.getDefault())
    }

    fun clock(t: Long): String = clock.get()!!.format(Date(t))

    /** 340ms · 1.2s · 14s · 4m 12s · 1h 03m */
    fun duration(ms: Long): String {
        val a = abs(ms)
        return when {
            a < 1_000 -> "${a}ms"
            a < 10_000 -> String.format(Locale.US, "%.1fs", a / 1000.0)
            a < 60_000 -> "${a / 1000}s"
            a < 3_600_000 -> "${a / 60_000}m ${(a / 1000) % 60}s"
            else -> String.format(Locale.US, "%dh %02dm", a / 3_600_000, (a / 60_000) % 60)
        }
    }

    /** Sub-millisecond precision only where it matters. */
    fun durationUs(us: Long): String = when {
        us < 1_000 -> String.format(Locale.US, "%.2fms", us / 1000.0)
        us < 10_000 -> String.format(Locale.US, "%.1fms", us / 1000.0)
        else -> duration(us / 1000)
    }

    /** Offset from session start: +0.42s, +12.3s, +4:12 */
    fun offset(ms: Long): String {
        val a = ms.coerceAtLeast(0)
        return when {
            a < 10_000 -> String.format(Locale.US, "+%.2fs", a / 1000.0)
            a < 60_000 -> String.format(Locale.US, "+%.1fs", a / 1000.0)
            a < 3_600_000 -> String.format(Locale.US, "+%d:%02d", a / 60_000, (a / 1000) % 60)
            else -> String.format(Locale.US, "+%dh%02d", a / 3_600_000, (a / 60_000) % 60)
        }
    }

    fun bytes(b: Long): String = when {
        b < 0 -> "–"
        b < 1024 -> "${b}B"
        b < 1024 * 1024 -> String.format(Locale.US, "%.1fKB", b / 1024.0)
        else -> String.format(Locale.US, "%.1fMB", b / (1024.0 * 1024))
    }

    fun count(n: Int): String = when {
        n < 1_000 -> n.toString()
        n < 10_000 -> String.format(Locale.US, "%.1fk", n / 1000.0)
        else -> "${n / 1000}k"
    }

    /** "Today 11:07" / "Yesterday 18:20" / "28 Nov, 09:12" */
    fun day(t: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = t }
        val today = Calendar.getInstance()
        val sameDay = c.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
            c.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
        today.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = c.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
            c.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
        return when {
            sameDay -> "Today " + hm.get()!!.format(Date(t))
            yesterday -> "Yesterday " + hm.get()!!.format(Date(t))
            else -> dayTime.get()!!.format(Date(t))
        }
    }

    fun simpleClass(fqcn: String): String = fqcn.substringAfterLast('.')
}
