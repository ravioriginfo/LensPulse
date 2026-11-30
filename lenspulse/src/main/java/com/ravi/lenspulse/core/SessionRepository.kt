package com.ravi.lenspulse.core

import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.Session
import java.io.File
import org.json.JSONObject

/**
 * Sessions on disk: `<dir>/<id>.jsonl` (entries) + `<id>.meta` (summary).
 * Reading is done off the main thread by callers.
 */
class SessionRepository(val dir: File) {

    init {
        dir.mkdirs()
    }

    fun entriesFile(id: String) = File(dir, "$id.jsonl")
    fun metaFile(id: String) = File(dir, "$id.meta")

    fun list(): List<Session> = dir.listFiles { f -> f.name.endsWith(".meta") }.orEmpty()
        .mapNotNull { f -> runCatching { EntryJson.sessionFromJson(JSONObject(f.readText())) }.getOrNull() }
        .sortedByDescending { it.startTime }

    fun load(id: String): List<PulseEntry> {
        val f = entriesFile(id)
        if (!f.exists()) return emptyList()
        val out = ArrayList<PulseEntry>()
        f.bufferedReader().useLines { lines ->
            lines.forEach { line ->
                if (line.isNotBlank()) {
                    runCatching { EntryJson.fromJson(JSONObject(line)) }.getOrNull()?.let(out::add)
                }
            }
        }
        return out
    }

    fun writeMeta(s: Session) {
        val tmp = File(dir, "${s.id}.meta.tmp")
        tmp.writeText(EntryJson.sessionToJson(s).toString())
        if (!tmp.renameTo(metaFile(s.id))) {
            metaFile(s.id).writeText(tmp.readText())
            tmp.delete()
        }
    }

    fun delete(id: String) {
        entriesFile(id).delete()
        metaFile(id).delete()
    }

    /** Keeps the newest [keep] sessions, never deleting [current]. */
    fun prune(keep: Int, current: String) {
        list().filter { it.id != current }.drop((keep - 1).coerceAtLeast(0)).forEach { delete(it.id) }
    }
}
