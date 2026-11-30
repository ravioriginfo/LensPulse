package com.ravi.lenspulse.code

import android.content.Context
import com.ravi.lenspulse.model.CallNode

/** A function's source excerpt, packed at build time by the LensPulse Gradle plugin. */
data class Snippet(val key: String, val file: String, val line: Int, val lines: List<String>) {
    val location: String get() = "$file:$line"
}

/**
 * Reads `assets/lenspulse/code-index/<module>.txt` (one per module that applies the plugin) once,
 * lazily, and merges them. Absent when the plugin isn't applied: every lookup then returns null and
 * the UI hides glimpses.
 */
object CodeIndex {
    private const val DIR = "lenspulse/code-index"

    @Volatile
    private var map: Map<String, Snippet>? = null

    fun load(context: Context): Map<String, Snippet> {
        map?.let { return it }
        val assets = context.assets
        val files = runCatching { assets.list(DIR) }.getOrNull().orEmpty().filter { it.endsWith(".txt") }.sorted()
        val merged = LinkedHashMap<String, Snippet>()
        for (f in files) {
            // One unreadable module must not hide the others.
            val part = runCatching { assets.open("$DIR/$f").bufferedReader().use { parse(it.readText()) } }.getOrNull()
            part?.forEach { (k, v) -> merged.putIfAbsent(k, v) }
        }
        map = merged
        return merged
    }

    val available: Boolean get() = map?.isNotEmpty() == true

    fun parse(text: String): Map<String, Snippet> {
        val out = LinkedHashMap<String, Snippet>()
        var key: String? = null
        var file = ""
        var line = 0
        val lines = ArrayList<String>()
        fun flush() {
            val k = key ?: return
            if (k !in out) out[k] = Snippet(k, file, line, lines.toList())
            lines.clear()
        }
        text.lineSequence().forEach { l ->
            when {
                l.startsWith("@@ ") -> {
                    flush()
                    val parts = l.substring(3).split('\t')
                    key = parts[0]
                    file = parts.getOrElse(1) { "" }
                    line = parts.getOrElse(2) { "0" }.toIntOrNull() ?: 0
                }
                l.startsWith("|") -> lines.add(l.substring(1))
            }
        }
        flush()
        return out
    }

    /**
     * Best snippet for a traced name. Names look like `SplashActivity.initSdk`,
     * `MainActivity.onCreate λ` (lambda inside onCreate) or `MainActivity.onCreate › onClick`
     * (anonymous listener defined in onCreate) — the latter two map to where the code is written.
     */
    fun find(name: String): Snippet? {
        val m = map ?: return null
        val clean = name.replace(" λ", "")
        val dot = clean.indexOf('.')
        if (dot <= 0) return m.values.firstOrNull { it.key.endsWith(".$clean") }
        val cls = clean.substring(0, dot)
        val tokens = listOf(cls) + clean.substring(dot + 1).split(" › ").map { it.trim() }
        val candidates = buildList {
            if (tokens.size >= 2) add(tokens[tokens.size - 2] + "." + tokens.last())
            add(cls + "." + tokens.last())
            if (tokens.size >= 2) add(cls + "." + tokens[1])
            add(cls + "Kt." + tokens.last())
        }
        return candidates.firstNotNullOfOrNull { m[it] }
    }

    /** Short method name of a traced node, as written in source: `CartRepository.add` -> `add`. */
    fun methodOf(name: String): String =
        name.replace(" λ", "").split(" › ").last().substringAfterLast('.').trim()

    /**
     * Where each child call happens inside [snippet], in order: the "code walk".
     * Returns (lineIndex, child) pairs; children not found in the excerpt are skipped.
     */
    fun walk(snippet: Snippet, node: CallNode): List<Pair<Int, CallNode>> {
        val out = ArrayList<Pair<Int, CallNode>>()
        var from = 1
        for (c in flatten(node)) {
            val fn = methodOf(c.name)
            val idx = (from until snippet.lines.size).firstOrNull { i ->
                val l = snippet.lines[i]
                l.contains("$fn(") || l.contains("$fn {") || l.contains("::$fn")
            } ?: (1 until snippet.lines.size).firstOrNull { snippet.lines[it].contains("$fn(") }
            if (idx != null) {
                out.add(idx to c)
                from = idx
            }
        }
        return out
    }

    /** Lambda wrappers are transparent: their children are what the function body calls. */
    private fun flatten(n: CallNode): List<CallNode> = n.children.flatMap {
        if (it.name.endsWith(" λ") && it.children.isNotEmpty()) flatten(it) else listOf(it)
    }
}
