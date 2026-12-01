# LensPulse

[![](https://jitpack.io/v/ravioriginfo/LensPulse.svg)](https://jitpack.io/#ravioriginfo/LensPulse)

See what your Android app is doing, right on the phone. Tap the floating bubble to see logs,
crashes, screens, taps, network calls and ANRs in one timeline.

## Setup

**1.** In `settings.gradle.kts`, add JitPack:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

**2.** In `app/build.gradle.kts`, add the dependency:

```kotlin
dependencies {
    implementation("com.github.ravioriginfo.LensPulse:lenspulse:0.1.3")
}
```

**3.** In your `Application`, install it:

```kotlin
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        LensPulse.install(this, true)
    }
}
```

Run the app and tap the bubble. That's it.

## Usage

Logs, crashes, screens, taps and ANRs are captured on their own. Add your own markers when you want:

```kotlin
LensPulse.stage("checkout")                        // mark a step
LensPulse.event("add_to_cart", mapOf("id" to 42))  // log an event with details
LensPulse.open(context)                            // open the screen from code
```

## Optional

**Network calls** — use `lenspulse-okhttp` instead of `lenspulse`, and add the interceptor:

```kotlin
implementation("com.github.ravioriginfo.LensPulse:lenspulse-okhttp:0.1.3")
```
```kotlin
OkHttpClient.Builder().addInterceptor(LensPulseInterceptor()).build()
```

**Your code's flow** — add the plugin to see which of your functions ran. Add JitPack to
`pluginManagement` in `settings.gradle.kts`, then the plugin in `app/build.gradle.kts`:

```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```
```kotlin
plugins {
    id("com.github.ravioriginfo.LensPulse") version "0.1.3"
}
```

**On/off switch** — keep the setting in one constant:

```kotlin
object AppSwitch {
    const val ENABLE_CODE_LENSPULSE = true   // false = off
}

LensPulse.install(this, AppSwitch.ENABLE_CODE_LENSPULSE)
```

With the plugin added, `false` removes LensPulse from your APK completely.

## More

All options, troubleshooting and details: **[docs/GUIDE.md](docs/GUIDE.md)**

Needs `minSdk` 26, `compileSdk` 36+ and Android Gradle Plugin 9.5+.
