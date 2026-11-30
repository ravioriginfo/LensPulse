package com.ravi.lenspulse.ui.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.ravi.lenspulse.ui.kit.Ui

/**
 * CodeGlance-style minimap: every row of the code map as a tiny line (indent + length = code
 * shape, colour = heat), with the visible window outlined. Tap or drag to jump.
 */
@SuppressLint("ViewConstructor")
class MiniMap(context: Context, private val ui: Ui) : View(context) {

    /** One line per list row. */
    data class Line(val indent: Int, val length: Float, val color: Int, val strong: Boolean)

    private var lines: List<Line> = emptyList()
    private var firstVisible = 0
    private var lastVisible = 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    var onJump: ((row: Int) -> Unit)? = null

    fun setLines(l: List<Line>) {
        lines = l
        invalidate()
    }

    fun setViewport(first: Int, last: Int) {
        if (first == firstVisible && last == lastVisible) return
        firstVisible = first
        lastVisible = last
        invalidate()
    }

    private fun rowHeight(): Float {
        if (lines.isEmpty()) return 0f
        return minOf(ui.dpf(5f), (height - paddingTop - paddingBottom).toFloat() / lines.size)
    }

    override fun onDraw(c: Canvas) {
        if (lines.isEmpty()) return
        val rh = rowHeight()
        val lineH = (rh * 0.6f).coerceAtLeast(1f)
        val w = (width - paddingLeft - paddingRight).toFloat()
        val indentW = ui.dpf(4f)
        // viewport
        if (lastVisible >= firstVisible) {
            paint.color = ui.tint(ui.text, 0.07f)
            rect.set(0f, paddingTop + firstVisible * rh - ui.dpf(1f), width.toFloat(),
                paddingTop + (lastVisible + 1) * rh + ui.dpf(1f))
            c.drawRoundRect(rect, ui.dpf(3f), ui.dpf(3f), paint)
        }
        lines.forEachIndexed { i, l ->
            val y = paddingTop + i * rh + (rh - lineH) / 2
            val x = paddingLeft + l.indent * indentW
            paint.color = l.color
            rect.set(x, y, x + ((w - l.indent * indentW) * l.length).coerceAtLeast(ui.dpf(3f)), y + lineH)
            c.drawRoundRect(rect, lineH / 2, lineH / 2, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (lines.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val row = ((e.y - paddingTop) / rowHeight()).toInt().coerceIn(0, lines.size - 1)
                onJump?.invoke(row)
            }
        }
        return true
    }
}
