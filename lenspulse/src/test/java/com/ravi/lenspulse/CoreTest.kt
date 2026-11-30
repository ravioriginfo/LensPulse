package com.ravi.lenspulse

import com.ravi.lenspulse.core.EntryJson
import com.ravi.lenspulse.core.PulseStore
import com.ravi.lenspulse.insights.FlowBuilder
import com.ravi.lenspulse.insights.FlowRow
import com.ravi.lenspulse.insights.InsightsEngine
import com.ravi.lenspulse.insights.StackFrames
import com.ravi.lenspulse.model.AnrEntry
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.EventEntry
import com.ravi.lenspulse.model.ExitEntry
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
import com.ravi.lenspulse.trace.PulseTrace
import com.ravi.lenspulse.tracker.ClickHandlers
import com.ravi.lenspulse.tracker.LogcatParser
import com.ravi.lenspulse.ui.screens.Lens
import com.ravi.lenspulse.ui.screens.TimelineFilter
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogcatParserTest {
    @Test
    fun parsesEpochThreadtime() {
        val l = LogcatParser.parse("1764481676.123  4321  4350 W Retrofit: slow response took 1200ms")!!
        assertEquals(1764481676123L, l.time)
        assertEquals(4321, l.pid)
        assertEquals(4350, l.tid)
        assertEquals(5, l.level)
        assertEquals("Retrofit", l.tag)
        assertEquals("slow response took 1200ms", l.message)
    }

    @Test
    fun tagWithSpacesAndColonInMessage() {
        val l = LogcatParser.parse("  1764481676.004  100  100 E AndroidRuntime: FATAL EXCEPTION: main")!!
        assertEquals("AndroidRuntime", l.tag)
        assertEquals("FATAL EXCEPTION: main", l.message)
        assertEquals(6, l.level)
    }

    @Test
    fun parsesClassicThreadtime() {
        val l = LogcatParser.parse("11-30 11:07:56.123  1234  5678 D MyTag: hello")!!
        assertEquals("MyTag", l.tag)
        assertEquals("hello", l.message)
        assertEquals(3, l.level)
    }

    @Test
    fun rejectsGarbage() {
        assertNull(LogcatParser.parse("--------- beginning of main"))
        assertNull(LogcatParser.parse("\tat com.app.Foo.bar(Foo.kt:1)"))
    }
}

class EntryJsonTest {
    private val all: List<PulseEntry> = listOf(
        LogEntry(1, 10, "main", 6, "Tag", "boom\nline2"),
        CrashEntry(2, 11, "main", ThrowableInfo("java.lang.IllegalStateException", "bad", listOf("com.app.A.b(A.kt:1)")),
            listOf(ThrowableInfo("java.io.IOException", null, emptyList()))),
        LifecycleEntry(3, 12, "main", "MainActivity", "onCreate", 18),
        ScreenEntry(4, 13, "main", "HomeFragment", true, "MainActivity"),
        TapEntry(5, 14, "main", "MainActivity", "btn_cart", "MaterialButton", "Add to cart", "MainActivity.onCreate λ", 10, 20),
        NetworkEntry(6, 15, "okhttp", "GET", "https://api.x.com/v1/items?page=2", 404, 230, 0, 120,
            mapOf("Accept" to "application/json"), mapOf("Content-Type" to "application/json"), null, "{\"e\":1}", "application/json", null),
        AnrEntry(7, 16, "main", 6100, true, listOf("java.lang.Thread.sleep(Native Method)")),
        StageEntry(8, 17, "main", "checkout_started"),
        EventEntry(9, 18, "main", "add_to_cart", mapOf("sku" to "A1")),
        ExitEntry(10, 19, "main", "ANR", "Input dispatching timed out", 5, true),
        TraceEntry(11, 20, "main", CallNode("A.onCreate", 20, 18_000, 1,
            mutableListOf(CallNode("A.initSdk", 21, 12_000, 2), CallNode("A.load", 22, 300))), true),
    )

    @Test
    fun roundTripsEveryKind() {
        all.forEach { e ->
            val back = EntryJson.fromJson(JSONObject(EntryJson.toJson(e).toString()))!!
            if (e is TraceEntry) {
                back as TraceEntry
                assertEquals(e.root.name, back.root.name)
                assertEquals(e.root.durUs, back.root.durUs)
                assertEquals(listOf("A.initSdk", "A.load"), back.root.children.map { it.name })
                assertEquals(2, back.root.children[0].count)
            } else {
                assertEquals(e, back)
            }
        }
    }

    @Test
    fun sessionRoundTrip() {
        val s = Session("20261130-110756-42", 1, 2, "1.0 (1)", "Google Pixel", "Android 16", 3, 1, true, "NPE: x")
        assertEquals(s, EntryJson.sessionFromJson(JSONObject(EntryJson.sessionToJson(s).toString())))
    }

    @Test
    fun unknownKindIsSkipped() {
        assertNull(EntryJson.fromJson(JSONObject("{\"k\":\"NOPE\"}")))
    }
}

class PulseStoreTest {
    @Test
    fun ringBufferKeepsNewestAndCountsHealth() {
        val store = PulseStore(3)
        val seen = ArrayList<Long>()
        store.setListener { seen.add(it.id) }
        repeat(5) { i -> store.add(LogEntry(store.nextId(), i.toLong(), "main", if (i == 4) 6 else 4, "T", "m$i")) }
        assertEquals(listOf(3L, 4L, 5L), store.snapshot().map { it.id })
        assertEquals(1, store.health.value.errors)
        assertEquals(5, seen.size)
        assertEquals(5L, store.version.value)
        store.clear()
        assertTrue(store.snapshot().isEmpty())
        assertEquals(0, store.health.value.issues)
    }
}

class StackFramesTest {
    private val pkgs = listOf("com.app")
    private val frames = listOf(
        "java.util.Objects.requireNonNull(Objects.java:233)",
        "com.app.CheckoutValidator.validate(CheckoutValidator.kt:12)",
        "com.app.MainActivity.crash(MainActivity.kt:88)",
        "android.view.View.performClick(View.java:7659)",
        "android.view.View.performClickInternal(View.java:7636)",
        "android.view.View\$PerformClick.run(View.java:30156)",
        "android.os.Handler.handleCallback(Handler.java:958)",
        "com.app.MainActivity.onCreate\$lambda\$0(MainActivity.kt:30)",
        "android.os.Looper.loop(Looper.java:294)",
        "android.app.ActivityThread.main(ActivityThread.java:8177)",
    )

    @Test
    fun groupsFrameworkRunsAndKeepsCaller() {
        val g = StackFrames.group(frames, pkgs)
        assertTrue(g[0] is StackFrames.Item.Framework) // where it blew up
        assertTrue(g[1] is StackFrames.Item.App)
        assertTrue(g[2] is StackFrames.Item.App)
        assertTrue(g[3] is StackFrames.Item.Folded)
        assertEquals(3, (g[3] as StackFrames.Item.Folded).frames.size)
        assertEquals("android.os.Handler.handleCallback(Handler.java:958)", (g[4] as StackFrames.Item.Framework).frame)
        assertTrue(g[5] is StackFrames.Item.App)
        assertTrue(g[6] is StackFrames.Item.Folded)
    }

    @Test
    fun shortNames() {
        assertEquals("CheckoutValidator.validate:12", StackFrames.short(frames[1]))
        assertEquals("MainActivity.onCreate\$lambda\$0:30", StackFrames.short(frames[7]))
        assertEquals("com.app.CheckoutValidator.validate(CheckoutValidator.kt:12)", StackFrames.firstAppFrame(frames, pkgs))
        assertFalse(StackFrames.isApp("com.application.X.y(X.kt:1)", pkgs))
    }
}

class InsightsTest {
    private fun screen(id: Long, t: Long, n: String) = ScreenEntry(id, t, "main", n, false)

    @Test
    fun journeyDwellAndCrashAttribution() {
        val entries = listOf(
            screen(1, 0, "Splash"),
            screen(2, 2_000, "Main"),
            LogEntry(3, 3_000, "main", 6, "T", "err"),
            screen(4, 10_000, "Checkout"),
            CrashEntry(5, 16_000, "main", ThrowableInfo("X", null, emptyList()), emptyList()),
        )
        val j = InsightsEngine.journey(entries, 20_000, entries.last() as CrashEntry)
        assertEquals(listOf("Splash", "Main", "Checkout"), j.map { it.screen })
        assertEquals(listOf(2_000L, 8_000L, 6_000L), j.map { it.dwellMs })
        assertEquals(listOf(false, false, true), j.map { it.crashedHere })
        assertEquals(1, j[1].issues)
    }

    @Test
    fun networkPercentilesAndBuckets() {
        fun n(id: Long, code: Int, d: Long) = NetworkEntry(id, id, "w", "GET", "https://x/y", code, d)
        val s = InsightsEngine.network(listOf(n(1, 200, 100), n(2, 200, 200), n(3, 404, 300), n(4, 500, 400), n(5, -1, 1000)))
        assertEquals(5, s.count)
        assertEquals(3, s.failures)
        assertEquals(300L, s.p50)
        assertEquals(400L, s.p95)
        assertEquals(listOf(2, 0, 1, 1, 1), s.statusBuckets.toList())
        assertEquals(1000L, s.slowest!!.durationMs)
    }

    @Test
    fun activityBucketsBySeverity() {
        val e = listOf(
            LogEntry(1, 0, "m", 4, "T", ""), LogEntry(2, 1, "m", 6, "T", ""),
            LogEntry(3, 12_000, "m", 5, "T", ""),
        )
        val a = InsightsEngine.activity(e, 0, 20_000, maxBuckets = 4)
        assertEquals(5_000L, a.bucketMs)
        assertEquals(1, a.errors[0]); assertEquals(1, a.other[0]); assertEquals(1, a.warnings[2])
        assertEquals(2, a.peak)
    }

    @Test
    fun slowCallsAreMainThreadAveragesDeduped() {
        val root = CallNode("Main.onCreate", 0, 50_000, 1, mutableListOf(CallNode("Price.priceFor", 0, 180_000, 5)))
        val bg = CallNode("Repo.sync", 0, 900_000)
        val s = InsightsEngine.slowCalls(listOf(TraceEntry(1, 0, "main", root, true), TraceEntry(2, 0, "w", bg, false)))
        assertEquals(listOf("Main.onCreate", "Price.priceFor"), s.map { it.name })
        assertEquals(36.0, s[1].durMs, 0.001)
    }

    @Test
    fun breadcrumbsSkipNoise() {
        val crash = CrashEntry(9, 9, "main", ThrowableInfo("X", null, emptyList()), emptyList())
        val e = listOf(
            LogEntry(1, 1, "m", 3, "T", "debug noise"),
            TapEntry(2, 2, "m", "Main", "btn", "Button", "Pay", null, 0, 0),
            LogEntry(3, 3, "m", 5, "T", "warn"),
            crash,
            LogEntry(4, 10, "m", 6, "T", "after"),
        )
        assertEquals(listOf(2L, 3L), InsightsEngine.breadcrumbs(e, crash).map { it.id })
    }
}

class FlowBuilderTest {
    @Test
    fun tapsOwnTheCodeTheyTriggerAndRootsAreExpanded() {
        val onCreate = CallNode("Main.onCreate", 100, 30_000, 1, mutableListOf(
            CallNode("Main.setupButtons", 100, 1_000, 1, mutableListOf(CallNode("Main.bind", 100, 10))),
            CallNode("Main.loadFeed", 101, 2_000)))
        val click = CallNode("Main.onCreate › λ", 2_100, 5_000, 1, mutableListOf(CallNode("Main.onCartClicked", 2_100, 4_000)))
        val entries = listOf(
            ScreenEntry(1, 90, "main", "MainActivity", false),
            TraceEntry(2, 100, "main", onCreate, true),
            TapEntry(3, 2_000, "main", "MainActivity", "btn_cart", "Button", "Add to cart", null, 0, 0),
            TraceEntry(4, 2_100, "main", click, true),
            StageEntry(5, 3_000, "main", "checkout_started"),
        )
        val rows = FlowBuilder.build(entries, emptySet(), 5_000)
        val kinds = rows.map { it.javaClass.simpleName }
        assertEquals(listOf("Screen", "Call", "Call", "Call", "Tap", "Call", "Call", "Stage"), kinds)
        assertEquals(1, (rows[4] as FlowRow.Tap).triggered)
        assertEquals(1, (rows[5] as FlowRow.Call).depth) // nested under the tap
        assertFalse((rows[2] as FlowRow.Call).expanded) // second level collapsed by default
        val key = (rows[2] as FlowRow.Call).key
        val expanded = FlowBuilder.build(entries, setOf(key), 5_000)
        assertEquals(rows.size + 1, expanded.size)
        assertEquals("Main.bind", (expanded[3] as FlowRow.Call).node.name)
    }
}

class PulseTraceTest {
    @Test
    fun buildsTreeCoalescesRepeatsAndSurvivesMissingExit() {
        val roots = ArrayList<CallNode>()
        PulseTrace.sink = { root, _, _ -> roots.add(root) }
        PulseTrace.reset()
        PulseTrace.active = true
        try {
            PulseTrace.enter("Main", "onCreate")
            PulseTrace.enter("Main", "bind")
            PulseTrace.exit("Main", "bind")
            PulseTrace.enter("Main", "bind")
            PulseTrace.exit("Main", "bind")
            PulseTrace.enter("Repo", "load")
            PulseTrace.enter("Repo", "parse") // throws: exit never called
            PulseTrace.exit("Repo", "load")
            PulseTrace.exit("Main", "onCreate")
            PulseTrace.flushIdle(force = true)
        } finally {
            PulseTrace.active = false
        }
        assertEquals(1, roots.size)
        val r = roots[0]
        assertEquals("Main.onCreate", r.name)
        assertEquals(listOf("Main.bind", "Repo.load"), r.children.map { it.name })
        assertEquals(2, r.children[0].count)
        assertEquals(listOf("Repo.parse"), r.children[1].children.map { it.name })
    }

    @Test
    fun inactiveRecordsNothing() {
        val roots = ArrayList<CallNode>()
        PulseTrace.sink = { root, _, _ -> roots.add(root) }
        PulseTrace.active = false
        PulseTrace.enter("A", "b")
        PulseTrace.exit("A", "b")
        PulseTrace.flushIdle(force = true)
        assertTrue(roots.isEmpty())
    }

    @Test
    fun readableNames() {
        assertEquals("MainActivity.onCreate › onClick", PulseTrace.displayName("MainActivity\$onCreate\$1", "onClick"))
        assertEquals("MainActivity.onCreate λ", PulseTrace.displayName("MainActivity", "onCreate\$lambda\$0"))
        assertEquals("MainActivity.setup λ", PulseTrace.displayName("MainActivity", "lambda\$setup\$2"))
        assertEquals("loadFeed", PulseTrace.displayName("", "loadFeed"))
        assertEquals("MainActivity.onCreate λ", ClickHandlers.pretty("com.app.MainActivity\$onCreate\$1"))
        assertEquals("MainActivity λ", ClickHandlers.pretty("com.app.MainActivity\$\$ExternalSyntheticLambda3"))
    }
}

class TimelineFilterTest {
    private val log = LogEntry(1, 100, "main", 3, "OkHttp", "GET /users 200")
    private val err = LogEntry(2, 200, "main", 6, "Billing", "purchase failed")
    private val net = NetworkEntry(3, 300, "w", "POST", "https://x/pay", 500, 10)
    private val trace = TraceEntry(4, 400, "main", CallNode("A.b", 400), true)
    private val stage = StageEntry(5, 500, "main", "pay")

    @Test
    fun lensesLevelsQueriesAndWindows() {
        val all = listOf(log, err, net, trace, stage)
        fun ids(f: TimelineFilter) = all.filter(f::accepts).map { it.id }
        assertEquals(listOf(1L, 2L, 3L, 5L), ids(TimelineFilter()))          // code hidden in All
        assertEquals(listOf(4L, 5L), ids(TimelineFilter(lens = Lens.CODE)))  // stages always kept as headers
        assertEquals(listOf(2L, 3L, 5L), ids(TimelineFilter(lens = Lens.ISSUES)))
        assertEquals(listOf(2L, 3L, 5L), ids(TimelineFilter(minLevel = 4)))
        assertEquals(listOf(1L), ids(TimelineFilter(query = "tag:okhttp")))
        assertEquals(listOf(2L, 3L), ids(TimelineFilter(query = "!users")).filter { it != 5L })
        assertEquals(listOf(2L, 3L), ids(TimelineFilter(window = 150L..350L)))
        assertNotNull(TimelineFilter().accepts(net))
    }
}
