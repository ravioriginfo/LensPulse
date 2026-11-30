package com.ravi.lenspulse.ui.kit

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.ravi.lenspulse.R
import com.ravi.lenspulse.model.Kind
import com.ravi.lenspulse.model.LogEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.Severity

/**
 * Design tokens + tiny view builders. Every screen is built from these so spacing, type and colour
 * stay identical everywhere (muscle memory: the same thing always looks the same).
 */
class Ui(val ctx: Context) {
    private val dm = ctx.resources.displayMetrics

    fun dp(v: Int): Int = (v * dm.density + 0.5f).toInt()
    fun dpf(v: Float): Float = v * dm.density
    fun color(id: Int): Int = ContextCompat.getColor(ctx, id)

    val bg get() = color(R.color.lp_bg)
    val header get() = color(R.color.lp_header)
    val time get() = color(R.color.lp_time)
    val codeBg get() = color(R.color.lp_code_bg)
    val codeLine get() = color(R.color.lp_code_line)
    val codeGutter get() = color(R.color.lp_code_gutter)
    val codeText get() = color(R.color.lp_code_text)
    val surface get() = color(R.color.lp_surface)
    val surface2 get() = color(R.color.lp_surface_2)
    val line get() = color(R.color.lp_line)
    val text get() = color(R.color.lp_text)
    val text2 get() = color(R.color.lp_text_2)
    val text3 get() = color(R.color.lp_text_3)
    val accent get() = color(R.color.lp_accent)
    val error get() = color(R.color.lp_error)
    val warn get() = color(R.color.lp_warn)
    val ok get() = color(R.color.lp_ok)

    val mono: Typeface = Typeface.MONOSPACE
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun severityColor(s: Severity) = color(
        when (s) {
            Severity.ERROR -> R.color.lp_error
            Severity.WARN -> R.color.lp_warn
            Severity.INFO -> R.color.lp_info
            Severity.DEBUG, Severity.VERBOSE -> R.color.lp_debug
        }
    )

    fun kindColor(k: Kind) = color(
        when (k) {
            Kind.LOG -> R.color.lp_debug
            Kind.CRASH -> R.color.lp_error
            Kind.ANR -> R.color.lp_warn
            Kind.EXIT -> R.color.lp_error
            Kind.LIFECYCLE -> R.color.lp_debug
            Kind.SCREEN -> R.color.lp_screen
            Kind.TAP -> R.color.lp_tap
            Kind.NETWORK -> R.color.lp_network
            Kind.STAGE, Kind.EVENT -> R.color.lp_accent
            Kind.TRACE -> R.color.lp_code
        }
    )

    /** Rail colour for a row: severity wins when it is a problem, otherwise the kind colour. */
    fun railColor(e: PulseEntry): Int = when {
        e.severity == Severity.ERROR -> error
        e.severity == Severity.WARN -> warn
        e is LogEntry -> severityColor(e.severity)
        else -> kindColor(e.kind)
    }

    fun tint(c: Int, alpha: Float) = ColorUtils.setAlphaComponent(c, (alpha * 255).toInt())

    // ---- drawables ---------------------------------------------------------------------------

    fun rounded(fill: Int, radiusDp: Int = 12, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dpf(radiusDp.toFloat())
            if (stroke != null) setStroke(dp(1), stroke)
        }

    /**
     * One row of a card: the card segment ([cardPos]: 0 top, 1 middle, 2 bottom, 3 single) and, for
     * code rows, an inset zinc band ([bandPos]: 0 first, 1 middle, 2 last, 3 only, -1 none). Stacked
     * rows draw one card with a code block inside it.
     */
    fun cardRow(cardPos: Int, bandPos: Int, fill: Int = surface): android.graphics.drawable.Drawable {
        val r = dpf(14f)
        val card = GradientDrawable().apply {
            setColor(fill)
            cornerRadii = when (cardPos) {
                0 -> floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                2 -> floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
                3 -> floatArrayOf(r, r, r, r, r, r, r, r)
                else -> FloatArray(8)
            }
        }
        if (bandPos < 0) return card
        val b = dpf(8f)
        val band = GradientDrawable().apply {
            setColor(codeBg)
            cornerRadii = when (bandPos) {
                0 -> floatArrayOf(b, b, b, b, 0f, 0f, 0f, 0f)
                2 -> floatArrayOf(0f, 0f, 0f, 0f, b, b, b, b)
                3 -> floatArrayOf(b, b, b, b, b, b, b, b)
                else -> FloatArray(8)
            }
        }
        val layers = android.graphics.drawable.LayerDrawable(arrayOf(card, band))
        val side = dp(BAND_INSET_DP)
        val bottom = if ((bandPos == 2 || bandPos == 3) && cardPos >= 2) dp(BAND_INSET_DP) else 0
        layers.setLayerInset(1, side, 0, side, bottom)
        return layers
    }

    fun ripple(content: android.graphics.drawable.Drawable?, radiusDp: Int = 12): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(tint(text, 0.10f)), content, rounded(0xFF000000.toInt(), radiusDp))

    // ---- views -------------------------------------------------------------------------------

    enum class T(val sp: Float, val colorRole: Int, val bold: Boolean = false, val monospace: Boolean = false) {
        Display(24f, 0, true), Title(16f, 0, true), Body(14f, 0), Sub(12.5f, 1), Caption(11f, 2),
        Overline(10.5f, 2, true), Mono(12f, 0, monospace = true), MonoSub(11.5f, 1, monospace = true),
        Number(20f, 0, true)
    }

    fun text(s: CharSequence? = null, t: T = T.Body, color: Int? = null, lines: Int = 0): TextView =
        TextView(ctx).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, t.sp)
            setTextColor(color ?: when (t.colorRole) { 1 -> text2; 2 -> text3; else -> this@Ui.text })
            typeface = when {
                t.monospace -> mono
                t.bold -> medium
                else -> Typeface.DEFAULT
            }
            if (t == T.Overline) {
                letterSpacing = 0.08f
                isAllCaps = true
            }
            if (t == T.Display || t == T.Number) letterSpacing = -0.01f
            includeFontPadding = false
            setLineSpacing(dpf(2f), 1f)
            if (lines > 0) {
                maxLines = lines
                ellipsize = TextUtils.TruncateAt.END
            }
        }

    /** Small rounded label, e.g. `GET`, `404`, `W`, `TAP`. Same shape everywhere. */
    fun pill(s: String, c: Int, filled: Boolean = false): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setTextColor(if (filled) surface else c)
        background = rounded(if (filled) c else tint(c, 0.13f), 6)
        setPadding(dp(6), dp(2), dp(6), dp(2))
        includeFontPadding = false
        gravity = Gravity.CENTER
    }

    fun row(gravity: Int = Gravity.CENTER_VERTICAL, vararg children: View): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity
            children.forEach { addView(it) }
        }

    fun column(vararg children: View): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        children.forEach { addView(it) }
    }

    /** Card: surface, 14dp radius, hairline border, 16dp padding. */
    fun card(title: String? = null, action: String? = null, onAction: (() -> Unit)? = null): LinearLayout =
        column().apply {
            background = rounded(surface, 14, line)
            setPadding(dp(14), dp(12), dp(14), dp(14))
            if (title != null) {
                val header = row(Gravity.CENTER_VERTICAL, text(title, T.Overline).apply { weight(1f) })
                if (action != null && onAction != null) {
                    header.addView(text(action, T.Caption, accent).apply {
                        typeface = medium
                        setPadding(dp(8), dp(4), 0, dp(4))
                        setOnClickListener { onAction() }
                    })
                }
                addView(header, lp(match = true).apply { bottomMargin = dp(10) })
            }
        }

    fun icon(res: Int, c: Int = text2, sizeDp: Int = 20, onClick: (() -> Unit)? = null): ImageView =
        ImageView(ctx).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(c)
            val pad = dp(10)
            setPadding(pad, pad, pad, pad)
            layoutParams = ViewGroup.LayoutParams(dp(sizeDp) + pad * 2, dp(sizeDp) + pad * 2)
            if (onClick != null) {
                background = ripple(null, 24)
                setOnClickListener { onClick() }
            }
        }

    fun space(hDp: Int = 0, wDp: Int = 0): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(if (wDp > 0) dp(wDp) else 0, if (hDp > 0) dp(hDp) else 0)
    }

    fun divider(): View = View(ctx).apply {
        setBackgroundColor(line)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
    }

    fun empty(title: String, hint: String): View = column(
        text(title, T.Title, text2).apply { gravity = Gravity.CENTER },
        space(6),
        text(hint, T.Sub, text3).apply { gravity = Gravity.CENTER },
    ).apply {
        gravity = Gravity.CENTER
        setPadding(dp(32), dp(48), dp(32), dp(48))
    }

    fun lp(match: Boolean = false, wrapH: Boolean = true): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        if (match) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT,
        if (wrapH) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
    )

    fun frameMatch() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    companion object {
        /** Inset of the zinc code block inside a card (sides, and below the last code row). */
        const val BAND_INSET_DP = 12
        /** Code rows start this far into the band; headers use the same edge for their title. */
        const val CODE_PAD_DP = 12
        /** Fixed width of the right-hand timing column, so durations line up. */
        const val TIME_COL_DP = 64
    }
}

fun View.weight(w: Float): View {
    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w)
    return this
}

fun View.margins(ui: Ui, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): View {
    val p = (layoutParams as? ViewGroup.MarginLayoutParams)
        ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    p.setMargins(ui.dp(l), ui.dp(t), ui.dp(r), ui.dp(b))
    layoutParams = p
    return this
}

fun View.clickable(ui: Ui, radiusDp: Int = 12, onClick: () -> Unit): View {
    foreground = ui.ripple(null, radiusDp)
    setOnClickListener { onClick() }
    return this
}
