# LensPulse

[![](https://jitpack.io/v/ravioriginfo/LensPulse.svg)](https://jitpack.io/#ravioriginfo/LensPulse)

See what your Android app is doing, right on the phone. Tap the floating bubble to see logs,
crashes, screens, taps, network calls and ANRs in one timeline.

| Tab | Shows | Needs |
|---|---|---|
| **Timeline** | Logs, screens, taps, crashes, your events, in time order | Quick start |
| **Sessions** | Past app runs, each reopenable | Quick start |
| **Insights** | Crashes, ANRs, freezes, slow and failed calls | Quick start |
| **Network** | Every HTTP call with headers and bodies | [Network add-on](#network-tab) |
| **Flow** | Which of your functions ran, with code snippets | [Gradle plugin](#flow-tab) |

---

## Quick start

Three copy-paste steps.

**1. `settings.gradle.kts`** — add JitPack in both blocks:

```kotlin
pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

**2. `app/build.gradle.kts`** — add the library:

```kotlin
dependencies {
    implementation("com.github.ravioriginfo.LensPulse:lenspulse:0.1.4")
}
```

**3. Your `Application`** — install it:

```kotlin
object AppSwitch {
    const val ENABLE_CODE_LENSPULSE = true   // false = LensPulse off
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        LensPulse.install(this, AppSwitch.ENABLE_CODE_LENSPULSE)
    }
}
```

Make sure the manifest uses it: `<application android:name=".App" ...>`.

**Run the app and tap the bubble.** Logs, crashes, screens, taps and ANRs are already captured.

### Or let your AI agent do it

**Claude Code**: install the plugin once, then ask it to "add LensPulse to this app":

```
/plugin marketplace add ravioriginfo/LensPulse
/plugin install lenspulse@lenspulse
```

**Other agents** (Cursor, Copilot, Codex, …): tell it *"Add LensPulse to this project by following
https://raw.githubusercontent.com/ravioriginfo/LensPulse/main/plugins/lenspulse/skills/lenspulse-setup/SKILL.md"*

The agent checks your project's SDK levels, adds the repository, dependency, plugin, switch and
`install()` call, adds the network interceptor if you use OkHttp or Retrofit, and builds to confirm.

---

## Add more

### Network tab

Swap `lenspulse` for `lenspulse-okhttp` (it includes the core library):

```kotlin
implementation("com.github.ravioriginfo.LensPulse:lenspulse-okhttp:0.1.4")
```

Add the interceptor to your OkHttp client (Retrofit uses it too):

```kotlin
val client = OkHttpClient.Builder()
    .addInterceptor(LensPulseInterceptor())
    .build()
```

Using Ktor, Volley or `HttpURLConnection`? Call `LensPulse.recordNetwork(...)` yourself — see below.

### Flow tab

Add the plugin to `app/build.gradle.kts`:

```kotlin
plugins {
    id("com.android.application")
    id("com.github.ravioriginfo.LensPulse") version "0.1.4"
}
```

### Everything together

`app/build.gradle.kts` with all tabs on:

```kotlin
plugins {
    id("com.android.application")
    id("com.github.ravioriginfo.LensPulse") version "0.1.4"
}

dependencies {
    implementation("com.github.ravioriginfo.LensPulse:lenspulse-okhttp:0.1.4")
}
```

---

## Use it in code

Everything is optional; LensPulse works without any of these.

```kotlin
LensPulse.stage("checkout")                                // section header in the timeline
LensPulse.event("add_to_cart", mapOf("id" to 42))         // event with details
val feed = LensPulse.trace("loadFeed") { repo.load() }    // time a block (no plugin needed)
LensPulse.open(context)                                   // open the LensPulse screen
```

| Call | What it does |
|---|---|
| `install(app, enabled, config)` | Start LensPulse (in `Application.onCreate`) |
| `stage(name)` | Mark a step, shown as a section header |
| `event(name, props)` | Log your own event with details |
| `trace(name) { … }` | Trace a block by hand, returns its result |
| `open(context)` | Open the LensPulse screen |
| `showBubble()` / `hideBubble()` | Show or hide the floating bubble |
| `setEnabled(context, on)` / `isEnabled()` | Pause or resume capture (remembered across launches) |
| `isAvailable()` | `true` if LensPulse is running in this build |
| `recordNetwork(method, url, code, durationMs, …)` | Log an HTTP call from a non-OkHttp client |

Example for a custom HTTP client:

```kotlin
LensPulse.recordNetwork(method = "GET", url = url, code = 200, durationMs = 120)
```

---

## Configure (optional)

Pass a config as the third argument:

```kotlin
LensPulse.install(
    this,
    AppSwitch.ENABLE_CODE_LENSPULSE,
    LensPulseConfig.Builder()
        .logcatMinLevel(Log.INFO)   // hide verbose/debug logs
        .shakeToToggle(true)        // shake the phone to pause/resume
        .showBubble(true)           // floating bubble on screen
        .keepSessions(10)           // past runs kept on disk
        .taps(true)                 // record taps
        .build(),
)
```

All options are in the [guide](docs/GUIDE.md#configuration).

---

## Turn it off

Set `ENABLE_CODE_LENSPULSE = false` and rebuild. Your `stage()`, `event()` and other calls keep
compiling and do nothing.

| | With the plugin | Without the plugin |
|---|---|---|
| `false` | LensPulse is **removed** from the APK | LensPulse doesn't start, but stays in the APK |

Write a plain `true` or `false` — the plugin can't read `BuildConfig.DEBUG`.

> With the plugin on, short snippets of your source code go into the APK. Don't ship a
> switched-on build to users.

---

## Troubleshooting

| Problem | Fix |
|---|---|
| No bubble | `install()` called in `Application.onCreate()` with `true`? `Application` in the manifest? |
| Dependency or plugin not found | `maven("https://jitpack.io")` in **both** blocks of `settings.gradle.kts` |
| Network tab empty | Interceptor added to the client that actually makes the calls? |
| Flow tab empty | Plugin added to that module? |

---

## More

Requires `minSdk` 26, `compileSdk` 36+ and Android Gradle Plugin 9.5+.

Multi-module apps, plugin options, header redaction and more: **[docs/GUIDE.md](docs/GUIDE.md)**
