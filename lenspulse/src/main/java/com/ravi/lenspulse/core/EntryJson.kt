package com.ravi.lenspulse.core

import com.ravi.lenspulse.model.AnrEntry
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.EventEntry
import com.ravi.lenspulse.model.ExitEntry
import com.ravi.lenspulse.model.Kind
import com.ravi.lenspulse.model.LifecycleEntry
import com.ravi.lenspulse.model.LogEntry
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.model.Session
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.model.TapEntry
import com.ravi.lenspulse.model.ThrowableInfo
import com.ravi.lenspulse.model.TraceEntry
import org.json.JSONArray
import org.json.JSONObject

/** One JSON object per line (JSONL). Short keys keep session files small. */
object EntryJson {

    fun toJson(e: PulseEntry): JSONObject {
        val o = JSONObject()
            .put("k", e.kind.name)
            .put("id", e.id)
            .put("t", e.time)
            .put("th", e.thread)
        when (e) {
            is LogEntry -> o.put("lv", e.level).put("tag", e.tag).put("msg", e.message)
            is CrashEntry -> o.put("err", throwable(e.error)).put("causes", JSONArray(e.causes.map(::throwable)))
            is LifecycleEntry -> o.put("c", e.component).put("ev", e.event).put("d", e.durationMs)
            is ScreenEntry -> o.put("n", e.name).put("frag", e.isFragment).putOpt("host", e.host)
            is TapEntry -> o.put("scr", e.screen).putOpt("vid", e.viewId).put("vc", e.viewClass)
                .putOpt("lbl", e.label).putOpt("h", e.handler).put("x", e.x).put("y", e.y)
            is NetworkEntry -> o.put("m", e.method).put("u", e.url).put("code", e.code).put("d", e.durationMs)
                .put("rqb", e.requestBytes).put("rsb", e.responseBytes)
                .put("rqh", JSONObject(e.requestHeaders as Map<*, *>)).put("rsh", JSONObject(e.responseHeaders as Map<*, *>))
                .putOpt("rq", e.requestBody).putOpt("rs", e.responseBody).putOpt("ct", e.contentType).putOpt("e", e.error)
            is AnrEntry -> o.put("b", e.blockedMs).put("sev", e.severe).put("st", JSONArray(e.mainStack))
            is StageEntry -> o.put("n", e.name)
            is EventEntry -> o.put("n", e.name).put("p", JSONObject(e.props as Map<*, *>))
            is ExitEntry -> o.put("r", e.reason).putOpt("desc", e.description).put("at", e.exitTime).put("imp", e.important)
            is TraceEntry -> o.put("root", node(e.root)).put("main", e.mainThread)
        }
        return o
    }

    fun fromJson(o: JSONObject): PulseEntry? {
        val kind = runCatching { Kind.valueOf(o.getString("k")) }.getOrNull() ?: return null
        val id = o.optLong("id")
        val t = o.optLong("t")
        val th = o.optString("th")
        return when (kind) {
            Kind.LOG -> LogEntry(id, t, th, o.optInt("lv", 4), o.optString("tag"), o.optString("msg"))
            Kind.CRASH -> CrashEntry(id, t, th, throwable(o.getJSONObject("err")),
                o.optJSONArray("causes").objects().map(::throwable))
            Kind.LIFECYCLE -> LifecycleEntry(id, t, th, o.optString("c"), o.optString("ev"), o.optLong("d", -1))
            Kind.SCREEN -> ScreenEntry(id, t, th, o.optString("n"), o.optBoolean("frag"), o.optStr("host"))
            Kind.TAP -> TapEntry(id, t, th, o.optString("scr"), o.optStr("vid"), o.optString("vc"),
                o.optStr("lbl"), o.optStr("h"), o.optInt("x"), o.optInt("y"))
            Kind.NETWORK -> NetworkEntry(id, t, th, o.optString("m"), o.optString("u"), o.optInt("code", -1),
                o.optLong("d"), o.optLong("rqb", -1), o.optLong("rsb", -1),
                o.optJSONObject("rqh").stringMap(), o.optJSONObject("rsh").stringMap(),
                o.optStr("rq"), o.optStr("rs"), o.optStr("ct"), o.optStr("e"))
            Kind.ANR -> AnrEntry(id, t, th, o.optLong("b"), o.optBoolean("sev"), o.optJSONArray("st").strings())
            Kind.STAGE -> StageEntry(id, t, th, o.optString("n"))
            Kind.EVENT -> EventEntry(id, t, th, o.optString("n"), o.optJSONObject("p").stringMap())
            Kind.EXIT -> ExitEntry(id, t, th, o.optString("r"), o.optStr("desc"), o.optLong("at"), o.optBoolean("imp"))
            Kind.TRACE -> TraceEntry(id, t, th, node(o.getJSONObject("root")), o.optBoolean("main"))
        }
    }

    fun sessionToJson(s: Session): JSONObject = JSONObject()
        .put("id", s.id).put("start", s.startTime).put("last", s.lastTime)
        .put("ver", s.appVersion).put("dev", s.device).put("os", s.os)
        .put("n", s.entryCount).put("err", s.errorCount)
        .put("crashed", s.crashed).putOpt("crash", s.crashTitle)

    fun sessionFromJson(o: JSONObject): Session = Session(
        id = o.getString("id"),
        startTime = o.optLong("start"),
        lastTime = o.optLong("last"),
        appVersion = o.optString("ver"),
        device = o.optString("dev"),
        os = o.optString("os"),
        entryCount = o.optInt("n"),
        errorCount = o.optInt("err"),
        crashed = o.optBoolean("crashed"),
        crashTitle = o.optStr("crash"),
    )

    private fun throwable(t: ThrowableInfo) = JSONObject()
        .put("type", t.type).putOpt("msg", t.message).put("fr", JSONArray(t.frames))

    private fun throwable(o: JSONObject) = ThrowableInfo(
        o.optString("type"), o.optStr("msg"), o.optJSONArray("fr").strings())

    private fun node(n: CallNode): JSONObject {
        val o = JSONObject().put("n", n.name).put("s", n.startMs).put("d", n.durUs)
        if (n.count != 1) o.put("c", n.count)
        if (n.dropped != 0) o.put("x", n.dropped)
        if (n.children.isNotEmpty()) o.put("ch", JSONArray(n.children.map(::node)))
        return o
    }

    private fun node(o: JSONObject): CallNode = CallNode(
        name = o.optString("n"),
        startMs = o.optLong("s"),
        durUs = o.optLong("d"),
        count = o.optInt("c", 1),
        children = o.optJSONArray("ch").objects().map(::node).toMutableList(),
        dropped = o.optInt("x", 0),
    )

    private fun JSONObject.optStr(key: String): String? =
        if (has(key) && !isNull(key)) optString(key) else null

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).map { optString(it) }

    private fun JSONObject?.stringMap(): Map<String, String> {
        if (this == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        keys().forEach { k -> out[k] = optString(k) }
        return out
    }
}
