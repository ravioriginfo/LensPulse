package com.ravi.lenspulse.sample

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Splash → Main: in LensPulse's Flow tab you see initSdk(), checkLogin(), goToMain() under it. */
class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            text = "LensPulse sample"
            textSize = 22f
            gravity = Gravity.CENTER
        })
        initSdk()
        val loggedIn = checkLogin()
        Handler(Looper.getMainLooper()).postDelayed({ goToMain(loggedIn) }, 700)
    }

    private fun initSdk() {
        Log.d(TAG, "initSdk: warming caches")
        loadRemoteConfig()
        Thread.sleep(60) // simulated SDK init on the main thread (shows amber in Flow)
    }

    private fun loadRemoteConfig() {
        Thread.sleep(25)
        Log.i(TAG, "remote config loaded: 12 keys")
    }

    private fun checkLogin(): Boolean {
        val token = SessionStore.readToken()
        Log.d(TAG, "checkLogin: token present=${token != null}")
        return token != null
    }

    private fun goToMain(loggedIn: Boolean) {
        Log.i(TAG, "goToMain loggedIn=$loggedIn")
        val next = if (OnboardingPrefs.hasSeen()) MainActivity::class.java else OnboardingActivity::class.java
        startActivity(Intent(this, next))
        finish()
    }

    private companion object {
        const val TAG = "Splash"
    }
}

object SessionStore {
    fun readToken(): String? {
        Thread.sleep(8)
        return "demo-token"
    }
}
