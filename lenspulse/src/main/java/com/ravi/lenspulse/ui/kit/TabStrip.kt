package com.ravi.lenspulse.ui.kit

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Slim text tabs with an accent underline. Same strip in the floating box and fullscreen, at the
 * top, always in the same order: Flow · Timeline · Network · Sessions · Insights.
 */
@SuppressLint("ViewConstructor")
class TabStrip(private val ui: Ui, items: List<Pair<Int, String>>) : HorizontalScrollView(ui.ctx) {
    private val row = LinearLayout(ui.ctx).apply { orientation = LinearLayout.HORIZONTAL }
    private val tabs = LinkedHashMap<Int, TextView>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var listener: ((Int) -> Unit)? = null
    private var reselect: (() -> Unit)? = null

    var selectedItemId: Int = items.first().first
        set(id) {
            val same = field == id
            field = id
            render()
            if (same) reselect?.invoke() else listener?.invoke(id)
        }

    init {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        setBackgroundColor(ui.header)
        items.forEach { (id, label) ->
            val t = ui.text(label, Ui.T.Sub).apply {
                gravity = Gravity.CENTER
                typeface = ui.medium
                setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(11))
                isSingleLine = true
                textSize = 13f
                setOnClickListener { selectedItemId = id }
            }
            tabs[id] = t
            row.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(row)
        setWillNotDraw(false)
        render()
    }

    fun setOnItemSelectedListener(l: (Int) -> Unit) {
        listener = l
    }

    fun setOnItemReselectedListener(l: () -> Unit) {
        reselect = l
    }

    private fun render() {
        tabs.forEach { (id, t) -> t.setTextColor(if (id == selectedItemId) ui.text else ui.text3) }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val t = tabs[selectedItemId] ?: return
        paint.color = ui.accent
        val inset = ui.dpf(14f)
        val h = ui.dpf(2.5f)
        canvas.drawRoundRect(t.left + inset, height - h, t.right - inset, height.toFloat(), h, h, paint)
    }
}
