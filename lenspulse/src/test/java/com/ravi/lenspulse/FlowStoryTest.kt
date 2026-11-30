package com.ravi.lenspulse

import com.ravi.lenspulse.insights.CodeMap
import com.ravi.lenspulse.insights.FlowStory
import com.ravi.lenspulse.insights.StepKind
import com.ravi.lenspulse.model.CallNode
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.LogEntry
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.model.ScreenEntry
import com.ravi.lenspulse.model.StageEntry
import com.ravi.lenspulse.model.TapEntry
import com.ravi.lenspulse.model.ThrowableInfo
import com.ravi.lenspulse.model.TraceEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowStoryTest {
    private fun trace(id: Long, t: Long, root: CallNode, main: Boolean = true) =
        TraceEntry(id, t, if (main) "main" else "io", root, main)

    private val entries = listOf(
        ScreenEntry(1, 0, "main", "SplashActivity", false),
        trace(2, 1, CallNode("SplashActivity.onCreate", 1, 170_000, 1, mutableListOf(
            CallNode("SplashActivity.initSdk", 2, 86_000), CallNode("SplashActivity.checkLogin", 3, 8_000)))),
        ScreenEntry(3, 2_000, "main", "CheckoutActivity", false),
        trace(4, 2_001, CallNode("CheckoutActivity.onCreate", 2_001, 13_000)),
        ScreenEntry(5, 2_010, "main", "AddressFragment", true, "CheckoutActivity"),
        TapEntry(6, 3_000, "main", "CheckoutActivity", "btn_continue", "Button", "Continue", null, 0, 0),
        trace(7, 3_010, CallNode("AddressFragment.page λ", 3_010, 5_000, 1, mutableListOf(
            CallNode("AddressFragment.continueToPayment", 3_010, 4_000, 1, mutableListOf(
                CallNode("AddressFragment.validate", 3_011, 1_000)))))),
        trace(8, 3_020, CallNode("Repo.sync", 3_020, 90_000), main = false),
        NetworkEntry(9, 3_100, "io", "GET", "https://x/a", 500, 80),
        LogEntry(10, 3_200, "main", 6, "T", "boom"),
        StageEntry(11, 3_300, "main", "checkout_started"),
        CrashEntry(12, 4_000, "main", ThrowableInfo("java.lang.IllegalStateException", "bad", emptyList()), emptyList()),
    )

    @Test
    fun chaptersStepsAndOutcomes() {
        val story = FlowStory.build(entries, 5_000)
        // Checkout host chapter folded into its fragment.
        assertEquals(listOf("SplashActivity", "AddressFragment"), story.map { it.title })
        val splash = story[0]
        assertEquals(StepKind.OPENED, splash.steps[0].kind)
        assertEquals(listOf("SplashActivity.onCreate", "SplashActivity.initSdk"), splash.steps[0].chain)
        assertTrue(splash.steps[0].slow)

        val addr = story[1]
        assertTrue(addr.crashed)
        assertEquals(listOf(StepKind.OPENED, StepKind.TAP, StepKind.STAGE, StepKind.CRASH), addr.steps.map { it.kind })
        assertEquals(listOf("CheckoutActivity.onCreate"), addr.steps[0].chain) // host's onCreate opens the fragment chapter
        val tap = addr.steps[1]
        assertEquals("Tapped \"Continue\"", tap.title)
        // Lambda wrapper skipped: the real handler leads.
        assertEquals(listOf("AddressFragment.continueToPayment", "AddressFragment.validate"), tap.chain)
        assertEquals(listOf("Repo.sync"), tap.bgChain)
        assertEquals(1, tap.requests)
        assertEquals(1, tap.failedRequests)
        assertEquals(1, tap.errors)
        assertEquals("IllegalStateException: bad", addr.steps[3].title)
    }

    @Test
    fun readableDropsKnownClass() {
        assertEquals(listOf("onNext", "requestOptIn", "Repo.save", "flush"),
            FlowStory.readable(listOf("Perm.onNext", "Perm.requestOptIn", "Repo.save", "Repo.flush"), "Perm"))
    }

    @Test
    fun codeMapGroupsByClassWithCallers() {
        val map = CodeMap.build(entries)
        val splash = map.first { it.name == "SplashActivity" }
        assertEquals(listOf("onCreate", "initSdk", "checkLogin"), splash.methods.map { it.name })
        val initSdk = splash.methods[1]
        assertEquals(listOf("SplashActivity.onCreate"), initSdk.callers)
        assertEquals(listOf("SplashActivity"), initSdk.screens)
        val cont = map.first { it.name == "AddressFragment" }.methods.first { it.name == "continueToPayment" }
        assertEquals(listOf("Tap \"Continue\"".removePrefix("Tap ")), cont.taps)
        assertEquals(listOf("AddressFragment.validate"), cont.callees)
    }
}
