package com.ravi.lenspulse.ui

import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.ravi.lenspulse.LensPulse

/** Fullscreen host for the same [LensPanel] the bubble expands into. */
class LensPulseActivity : AppCompatActivity() {
    private var panel: LensPanel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rt = LensPulse.runtime
        if (rt == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        val p = LensPanel(this, rt, LensPanel.Mode.FULLSCREEN, object : LensPanel.Callbacks {
            override fun onClose() = finish()
        })
        panel = p
        setContentView(p.view)
        ViewCompat.setOnApplyWindowInsetsListener(p.view) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            p.applyInsets(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!p.onBack()) finish()
            }
        })
        p.start()
    }

    override fun onDestroy() {
        panel?.destroy()
        LensPulse.runtime?.toolVisible = false
        super.onDestroy()
    }
}
