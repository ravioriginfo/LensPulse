package com.ravi.lenspulse.ui

import android.view.View
import com.ravi.lenspulse.core.LensPulseRuntime
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.Session
import com.ravi.lenspulse.ui.kit.Ui
import com.ravi.lenspulse.ui.screens.TimelineFilter
import kotlinx.coroutines.CoroutineScope

/** What every tab renders from. */
data class ScreenData(
    val entries: List<PulseEntry>,
    val session: Session,
    val live: Boolean,
    val now: Long,
    val appPackages: List<String>,
)

/** What tabs may ask of the shell (floating panel or fullscreen activity — same contract). */
interface Host {
    val ui: Ui
    val rt: LensPulseRuntime
    val data: ScreenData
    val scope: CoroutineScope
    fun openDetail(e: PulseEntry)
    fun showTimeline(filter: TimelineFilter)
    fun openSession(s: Session, focusCrash: Boolean = false)
}

interface Screen {
    val view: View
    fun bind(data: ScreenData)
    fun onShown() {}
}

/** Survives panel re-creation when the user moves between activities or expands/shrinks. */
class PanelState {
    var tab: Int = 0
    var snapshotId: String? = null
    var x: Int = 0
    var y: Int = 0
    /** Panel size in px; 0 = not placed yet (use saved prefs / defaults). */
    var w: Int = 0
    var h: Int = 0
}
