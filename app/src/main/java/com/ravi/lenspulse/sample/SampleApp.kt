package com.ravi.lenspulse.sample

import android.app.Application
import android.util.Log
import com.ravi.lenspulse.LensPulse
import com.ravi.lenspulse.LensPulseConfig
import com.ravi.lenspulse.okhttp.LensPulseInterceptor
import okhttp3.OkHttpClient

class SampleApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // The whole integration: one call, as early as possible.
        LensPulse.install(
            this,
            AppSwitch.ENABLE_CODE_LENSPULSE,
            LensPulseConfig.Builder()
                .logcatMinLevel(Log.VERBOSE)
                .shakeToToggle(true)
                .build(),
        )
        Log.i("SampleApp", "Application created")
    }

    companion object {
        val http: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .addInterceptor(LensPulseInterceptor())
                .build()
        }
    }
}

/** This app's LensPulse switch, same for debug and release. Flip and rebuild. */
object AppSwitch {
    const val ENABLE_CODE_LENSPULSE = true
}
