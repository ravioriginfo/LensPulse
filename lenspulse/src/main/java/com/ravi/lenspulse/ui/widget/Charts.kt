package com.ravi.lenspulse.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.ravi.lenspulse.insights.Activity
import com.ravi.lenspulse.ui.kit.Ui

/**
 * Stacked activity bars: neutral for normal traffic, amber for warnings, red for errors on top.
 * Bars are rounded and evenly spaced; tapping a bar reports its index (opens that time window).
 */
@SuppressLint("ViewConstructor")
class ActivityChart(context: Context, private val ui: Ui) : View(context) {
    private var data: Activity? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var selected = -1
    var onBarTap: ((index: Int) -> Unit)? = null

    fun set(a: Activity) {
        data = a
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), ui.dp(64))
    }

    override fun onDraw(c: Canvas) {
        val a = data ?: return
        val n = a.size
        if (n == 0) return
        val peak = a.peak.coerceAtLeast(1)
        val gap = ui.dpf(2f)
        val w = (width - gap * (n - 1)) / n
        val h = height.toFloat()
        val r = minOf(w / 2, ui.dpf(2f))
        for (i in 0 until n) {
            val x = i * (w + gap)
            // baseline tick so empty buckets still show the time axis
            paint.color = ui.tint(ui.text3, 0.18f)
            rect.set(x, h - ui.dpf(2f), x + w, h)
            c.drawRoundRect(rect, r, r, paint)
            var top = h
            fun seg(v: Int, color: Int) {
                if (v <= 0) return
                val sh = (v.toFloat() / peak) * (h - ui.dpf(4f))
                paint.color = if (selected == -1 || selected == i) color else ui.tint(color, 0.35f)
                rect.set(x, top - sh.coerceAtLeast(ui.dpf(2f)), x + w, top)
                c.drawRoundRect(rect, r, r, paint)
                top = rect.top - ui.dpf(1f)
            }
            seg(a.other[i], ui.tint(ui.text2, 0.45f))
            seg(a.warnings[i], ui.warn)
            seg(a.errors[i], ui.error)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val a = data ?: return false
        if (a.size == 0 || onBarTap == null) return false
        val i = ((e.x / width) * a.size).toInt().coerceIn(0, a.size - 1)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                selected = i; invalidate()
            }
            MotionEvent.ACTION_UP -> {
                selected = -1; invalidate(); onBarTap?.invoke(i)
            }
            MotionEvent.ACTION_CANCEL -> {
                selected = -1; invalidate()
            }
        }
        return true
    }
}

/** Thin horizontal proportion bar (e.g. HTTP 2xx/3xx/4xx/5xx/failed). */
@SuppressLint("ViewConstructor")
class SegmentBar(context: Context, private val ui: Ui) : View(context) {
    private var values = IntArray(0)
    private var colors = IntArray(0)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun set(values: IntArray, colors: IntArray) {
        this.values = values
        this.colors = colors
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), ui.dp(8))
    }

    override fun onDraw(c: Canvas) {
        val total = values.sum()
        val h = height.toFloat()
        val r = h / 2
        paint.color = ui.surface2
        rect.set(0f, 0f, width.toFloat(), h)
        c.drawRoundRect(rect, r, r, paint)
        if (total == 0) return
        var x = 0f
        val gap = ui.dpf(2f)
        values.forEachIndexed { i, v ->
            if (v == 0) return@forEachIndexed
            val w = width * v.toFloat() / total
            paint.color = colors[i]
            rect.set(x, 0f, (x + w - gap).coerceAtLeast(x + h), h)
            c.drawRoundRect(rect, r, r, paint)
            x += w
        }
    }
}

/** A duration bar: fraction of the track filled, coloured by how slow it is. */
@SuppressLint("ViewConstructor")
class DurationBar(context: Context, private val ui: Ui, private val heightDp: Int = 4) : View(context) {
    private var fraction = 0f
    private var color = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun set(fraction: Float, color: Int) {
        this.fraction = fraction.coerceIn(0f, 1f)
        this.color = color
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), ui.dp(heightDp))
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val r = h / 2
        paint.color = ui.tint(ui.text3, 0.15f)
        rect.set(0f, 0f, width.toFloat(), h)
        c.drawRoundRect(rect, r, r, paint)
        paint.color = color
        rect.set(0f, 0f, (width * fraction).coerceAtLeast(h), h)
        c.drawRoundRect(rect, r, r, paint)
    }
}

/** Colour for a duration on the main thread: <16ms calm, <100ms amber (dropped frames), else red. */
fun Ui.durationColor(ms: Double, mainThread: Boolean = true): Int = when {
    !mainThread -> tint(text2, 0.6f)
    ms >= 100 -> error
    ms >= 16 -> warn
    else -> tint(accent, 0.7f)
}
