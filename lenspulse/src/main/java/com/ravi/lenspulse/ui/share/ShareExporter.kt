package com.ravi.lenspulse.ui.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.ravi.lenspulse.core.EntryJson
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.insights.InsightsEngine
import com.ravi.lenspulse.model.TraceEntry
import com.ravi.lenspulse.ui.ScreenData
import com.ravi.lenspulse.ui.kit.Describe
import com.ravi.lenspulse.ui.kit.Format
import java.io.File

/** Own subclass so the authority never clashes with the host app's FileProvider. */
class LensPulseFileProvider : FileProvider()

/** Shares a readable report (.txt) plus the raw session (.jsonl) for tooling. */
object ShareExporter {

    fun export(ctx: Context, rt: LensPulseRuntime, d: ScreenData): Intent {
        val dir = File(ctx.cacheDir, "lenspulse").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val base = "lenspulse-${d.session.id}"
        val txt = File(dir, "$base.txt")
        txt.writeText(report(d))
        val json = File(dir, "$base.jsonl")
        json.bufferedWriter().use { w ->
            w.write(EntryJson.sessionToJson(d.session).toString())
            w.newLine()
            d.entries.forEach { w.write(EntryJson.toJson(it).toString()); w.newLine() }
        }
        val authority = ctx.packageName + ".lenspulse.files"
        val uris = arrayListOf<Uri>(
            FileProvider.getUriForFile(ctx, authority, txt),
            FileProvider.getUriForFile(ctx, authority, json),
        )
        return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "LensPulse session ${Format.day(d.session.startTime)}" +
                if (d.session.crashed) " (crashed)" else "")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun report(d: ScreenData): String = buildString {
        val s = InsightsEngine.compute(d.entries, d.session.startTime, d.now)
        appendLine("LensPulse session ${d.session.id}")
        appendLine("${d.session.appVersion} · ${d.session.device} · ${d.session.os}")
        appendLine("Duration ${Format.duration(s.durationMs)} · ${s.total} events")
        appendLine("Crashes ${s.health.crashes} · ANR/freezes ${s.health.anrs} · error logs ${s.health.errors} · HTTP failures ${s.health.httpFailures}")
        appendLine()
        if (s.journey.isNotEmpty()) {
            appendLine("Journey")
            appendLine(s.journey.joinToString("  →  ") {
                it.screen + " " + Format.duration(it.dwellMs) + if (it.crashedHere) " ✕" else ""
            })
            appendLine()
        }
        s.lastCrash?.let { c ->
            appendLine("=== Crash ===")
            appendLine(Describe.full(c))
            appendLine()
            appendLine("What happened before:")
            InsightsEngine.breadcrumbs(d.entries, c).forEach {
                appendLine("  " + Format.offset(it.time - d.session.startTime) + "  " + Describe.badge(it) + "  " + Describe.title(it, d.appPackages))
            }
            appendLine()
        }
        appendLine("=== Timeline ===")
        d.entries.forEach { e ->
            if (e is TraceEntry && e.root.durUs < 16_000) return@forEach
            append(Format.clock(e.time)).append("  ").append(Format.offset(e.time - d.session.startTime).padEnd(8))
                .append(Describe.badge(e).padEnd(7)).append(Describe.title(e, d.appPackages))
            Describe.subtitle(e, d.appPackages)?.takeIf { it.isNotBlank() }?.let { append("  —  ").append(it.replace('\n', ' ')) }
            appendLine()
        }
    }
}
