package com.ravi.lenspulse.code

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan

/** Tiny Kotlin/Java highlighter: keywords, strings, comments, numbers, calls. One line at a time. */
object Syntax {
    data class Palette(val text: Int, val keyword: Int, val string: Int, val comment: Int, val number: Int, val call: Int)

    private val KEYWORDS = setOf(
        "fun", "val", "var", "if", "else", "when", "for", "while", "do", "return", "class", "object", "interface",
        "private", "public", "protected", "internal", "override", "open", "abstract", "data", "sealed", "companion",
        "true", "false", "null", "this", "super", "is", "in", "as", "try", "catch", "finally", "throw", "import",
        "package", "suspend", "inline", "lateinit", "const", "new", "static", "final", "void", "int", "long",
        "boolean", "break", "continue", "by", "lazy", "init", "constructor",
    )
    private val TOKEN = Regex("""//.*$|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])'|\b\d+(?:\.\d+)?[fLd]?\b|\b[A-Za-z_]\w*\b(?=\s*\()|\b[A-Za-z_]\w*\b""")

    fun highlight(line: String, p: Palette): CharSequence {
        if (line.isEmpty()) return line
        val s = SpannableString(line)
        s.setSpan(ForegroundColorSpan(p.text), 0, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        for (m in TOKEN.findAll(line)) {
            val t = m.value
            val color = when {
                t.startsWith("//") -> p.comment
                t.startsWith("\"") || t.startsWith("'") -> p.string
                t[0].isDigit() -> p.number
                t in KEYWORDS -> p.keyword
                line.startsWith("(", m.range.last + 1) || line.substring(m.range.last + 1).trimStart().startsWith("(") -> p.call
                t[0].isUpperCase() -> p.text
                else -> null
            } ?: continue
            s.setSpan(ForegroundColorSpan(color), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (color == p.keyword) {
                s.setSpan(StyleSpan(Typeface.NORMAL), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return s
    }
}
