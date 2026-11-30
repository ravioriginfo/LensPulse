package com.ravi.lenspulse.sample

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.ravi.lenspulse.LensPulse

/**
 * Onboarding 1 → 2 → 3 (fragments), with Next / Skip. Gives LensPulse a real multi-screen
 * journey to tell: Splash → Welcome → Features → Permissions → Main.
 */
class OnboardingActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(FrameLayout(this).apply { id = R.id.onboarding_container })
        LensPulse.stage("onboarding_started")
        if (savedInstanceState == null) showPage(0)
    }

    fun showPage(index: Int) {
        val page = when (index) {
            0 -> WelcomeFragment()
            1 -> FeaturesFragment()
            else -> PermissionsFragment()
        }
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(R.id.onboarding_container, page)
            .apply { if (index > 0) addToBackStack(null) }
            .commit()
    }

    fun finishOnboarding(skipped: Boolean) {
        LensPulse.event("onboarding_done", mapOf("skipped" to skipped))
        OnboardingPrefs.markSeen()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}

abstract class OnboardingPage(
    private val step: Int,
    private val title: String,
    private val body: String,
    private val nextId: Int,
) : Fragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val ctx = requireContext()
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(64, 0, 64, 0)
            addView(TextView(ctx).apply { text = "Step $step of 3"; alpha = 0.6f })
            addView(TextView(ctx).apply { text = title; textSize = 26f; setPadding(0, 16, 0, 16) })
            addView(TextView(ctx).apply { text = body; textSize = 16f; alpha = 0.8f })
            addView(MaterialButton(ctx).apply {
                id = nextId
                text = if (step == 3) "Get started" else "Next"
                setOnClickListener { onNext() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = 48 })
            if (step < 3) addView(MaterialButton(ctx, null, android.R.attr.borderlessButtonStyle).apply {
                id = R.id.btn_skip
                text = "Skip"
                setOnClickListener { onSkip() }
            })
        }
    }

    protected val host get() = requireActivity() as OnboardingActivity

    abstract fun onNext()

    private fun onSkip() {
        Log.i("Onboarding", "skipped at step $step")
        host.finishOnboarding(skipped = true)
    }
}

class WelcomeFragment : OnboardingPage(1, "Welcome", "Shop faster with a smarter cart.", R.id.btn_next_1) {
    override fun onNext() {
        loadHeroImage()
        host.showPage(1)
    }

    private fun loadHeroImage() {
        Thread.sleep(12)
        Log.d("Onboarding", "hero image decoded")
    }
}

class FeaturesFragment : OnboardingPage(2, "Features", "Track orders, save favourites, pay in one tap.", R.id.btn_next_2) {
    override fun onNext() {
        prefetchCatalog()
        host.showPage(2)
    }

    private fun prefetchCatalog() {
        Thread({
            try {
                SampleApp.http.newCall(okhttp3.Request.Builder().url("https://httpbin.org/json").build())
                    .execute().close()
            } catch (e: java.io.IOException) {
                Log.w("Onboarding", "catalog prefetch failed: ${e.message}")
            }
        }, "catalog-prefetch").start()
    }
}

class PermissionsFragment : OnboardingPage(3, "Notifications", "Get told when your order ships.", R.id.btn_next_3) {
    override fun onNext() {
        requestNotificationOptIn()
        host.finishOnboarding(skipped = false)
    }

    private fun requestNotificationOptIn() {
        Log.i("Onboarding", "notification opt-in: granted")
    }
}

object OnboardingPrefs {
    @Volatile
    private var seen = false

    fun hasSeen(): Boolean = seen

    fun markSeen() {
        Thread.sleep(3)
        seen = true
    }
}
