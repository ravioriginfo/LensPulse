# LensPulse guide

Everything beyond the [README](../README.md) quick start.

- [Tabs](#tabs)
- [Full setup](#full-setup)
- [The switch](#the-switch)
- [API](#api)
- [Configuration](#configuration)
- [Gradle plugin options](#gradle-plugin-options)
- [Multi-module apps](#multi-module-apps)
- [Good to know](#good-to-know)
- [Troubleshooting](#troubleshooting)
- [Working on LensPulse](#working-on-lenspulse)

## Tabs

| Tab | Shows | Needs |
|---|---|---|
| **Flow** | Your functions that ran, as a call tree, with a code snippet for each | Gradle plugin |
| **Timeline** | Logcat, lifecycle, taps, stages, events, network and crashes in time order | — |
| **Network** | Every HTTP call with headers and bodies | `lenspulse-okhttp` + interceptor |
| **Sessions** | Past app runs (last 10 by default), each reopenable | — |
| **Insights** | Crashes, ANRs, freezes, slow and failed calls, summarised | — |

The bubble floats over your own activities; no overlay permission is needed.

## Full setup

Everything at once: library, network capture, Flow tab and the switch.

`settings.gradle.kts`:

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

`app/build.gradle.kts`:

```kotlin
plugins {
    id("com.android.application")
    id("com.github.ravioriginfo.LensPulse") version "0.1.4"
}

dependencies {
    // includes the core library
    implementation("com.github.ravioriginfo.LensPulse:lenspulse-okhttp:0.1.4")
}
```

Your `Application`:

```kotlin
object AppSwitch {
    const val ENABLE_CODE_LENSPULSE = true
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        LensPulse.install(this, AppSwitch.ENABLE_CODE_LENSPULSE)
    }
}
```

Your OkHttp client (Retrofit uses it too):

```kotlin
OkHttpClient.Builder().addInterceptor(LensPulseInterceptor()).build()
```

Artifacts, all `com.github.ravioriginfo.LensPulse:<name>:<version>`:

| Name | What |
|---|---|
| `lenspulse` | The library |
| `lenspulse-okhttp` | Network interceptor, includes `lenspulse` |
| `lenspulse-noop`, `lenspulse-okhttp-noop` | Empty versions; the plugin uses them when the switch is off |

## The switch

`ENABLE_CODE_LENSPULSE` is one constant in your app. It applies to debug and release alike; flip
it and rebuild.

| | `true` | `false` |
|---|---|---|
| `LensPulse.install()` | Starts LensPulse | Does nothing |
| Plugin | Traces your code, packs snippets | Skips both |
| Dependencies | Real libraries | Swapped for the no-op versions |
| APK | Contains LensPulse | No LensPulse code, resources or snippets |

No other code changes: calls like `LensPulse.stage()` keep compiling and do nothing.

Without the plugin, `install(this, false)` still stops LensPulse from starting, but the library
stays in the APK.

How the plugin finds the constant:

- It looks in your module's `src/` (then the rest of the project) for
  `ENABLE_CODE_LENSPULSE = true|false`.
- Write a literal `true` or `false`. `= BuildConfig.DEBUG` isn't recognised; the plugin then treats
  LensPulse as on.
- Declare it once per project.
- Apply the plugin in the **app** module: that's where the swap happens.

## API

```kotlin
LensPulse.stage("checkout_started")                       // section header in the timeline
LensPulse.event("added_to_cart", mapOf("sku" to sku))    // breadcrumb with properties
val feed = LensPulse.trace("loadFeed") { repo.load() }   // trace a block by hand
```

| Call | Purpose |
|---|---|
| `install(app, enabled, config = default)` | Start LensPulse |
| `stage(name)` | Milestone, shown as a section header |
| `event(name, props)` | Custom breadcrumb |
| `trace(name) { … }` | Trace a block manually (without the plugin) |
| `recordNetwork(method, url, code, durationMs, …)` | Record a call from a non-OkHttp client (Ktor, Volley, `HttpURLConnection`) |
| `open(context)` | Open the LensPulse screen |
| `showBubble()` / `hideBubble()` | Show or hide the bubble |
| `setEnabled(context, on)` / `isEnabled()` | Turn capture on/off at runtime (remembered across launches) |
| `isAvailable()` | Whether LensPulse is installed in this run |

## Configuration

```kotlin
LensPulse.install(
    this,
    AppSwitch.ENABLE_CODE_LENSPULSE,
    LensPulseConfig.Builder()
        .logcatMinLevel(Log.INFO)
        .shakeToToggle(true)
        .build(),
)
```

| Option | Default | |
|---|---|---|
| `enabledByDefault(Boolean)` | `true` | Whether capture starts on (a shake or `setEnabled` choice is remembered) |
| `availability(…)` | `DEBUG_ONLY` | `NEVER` turns LensPulse off even when the switch is on |
| `logcat(Boolean)` / `logcatMinLevel(Int)` | `true` / `Log.DEBUG` | Logcat from your process |
| `crashes(Boolean)` | `true` | Uncaught exceptions |
| `lifecycle(Boolean)` | `true` | Activity and fragment screens |
| `taps(Boolean)` | `true` | Taps on views |
| `anr(Boolean)` / `anrThresholdMs` / `freezeThresholdMs` | `true` / 5000 / 1000 | Main-thread hangs |
| `exitReasons(Boolean)` | `true` | Why the previous run ended |
| `codeFlow(Boolean)` / `traceDepth(Int)` | `true` / 6 | Flow recording and call depth (1–16) |
| `maxEntries(Int)` | 5000 | Entries kept per session |
| `keepSessions(Int)` | 10 | Past sessions kept on disk |
| `showBubble(Boolean)` | `true` | Show the floating bubble |
| `shakeToToggle(Boolean)` | `false` | Shake the phone to turn capture on/off |
| `appPackages(vararg String)` | app package | Packages counted as "your code" |

## Gradle plugin options

All optional:

```kotlin
lensPulse {
    tracePackages.add("com.myapp")        // what to trace. Default: the module namespace
    excludes.add("com.myapp.generated")   // packages to skip
    variants.addAll("debug")              // only these variants. Default: all
    enabled.set(true)                     // turn the plugin off for this module
}
```

- Add `@LensTrace` to a function to force it into the trace.
- Getters, setters, `toString`/`equals`/`hashCode`, drawing and touch callbacks are skipped.

## Multi-module apps

Apply the plugin in every module whose code you want in the Flow tab:

```kotlin
// feature/cart/build.gradle.kts
plugins {
    id("com.android.library")
    id("com.github.ravioriginfo.LensPulse") version "0.1.4"
}
```

Each module packs its own snippets and the app loads them all. Library modules follow the app's
switch.

## Good to know

- **Source code goes into the APK** when the plugin is on: short snippets of your functions feed
  the Flow tab. Don't ship a switched-on build to users.
- **Network bodies are kept** up to 250 KB. `Authorization`, `Cookie`, `Set-Cookie`,
  `Proxy-Authorization` and `X-Api-Key` are redacted; pass your own set with
  `LensPulseInterceptor(redactHeaders = setOf(…))`.
- **Build cost is small**: tracing uses AGP's incremental class transform, and the snippet index
  only re-reads changed files.
- **Runtime cost**: every traced function records entry and exit. Add hot packages to `excludes`.
- **Snippets are best-effort**: cut from source text, at most 24 lines per function.

## Troubleshooting

| Symptom | Check |
|---|---|
| No bubble | `install()` called in `Application.onCreate()` with `true`? `Application` registered in the manifest? Shaken off? |
| Dependency or plugin not found | `maven("https://jitpack.io")` in the right block (`dependencyResolutionManagement` for dependencies, `pluginManagement` for the plugin). Check the version's build at [jitpack.io/#ravioriginfo/LensPulse](https://jitpack.io/#ravioriginfo/LensPulse) |
| Flow tab empty | Plugin applied to that module? Package inside `tracePackages`? Variant left out by `variants`? |
| Network tab empty | Interceptor added to the client that actually makes the calls |
| Switch `false` but LensPulse still in the APK | Plugin applied to the **app** module? Value written as a literal `false`? |
| Which library was picked? | `./gradlew :app:dependencies --configuration debugRuntimeClasspath` and look for `lenspulse -> lenspulse-noop` |

Version `0.1.0` needs an extra `eachPlugin { useModule(…) }` block for the plugin; use `0.1.1` or
later instead.

## Working on LensPulse

For changing LensPulse itself, not for using it.

**Release a version:** bump `lensPulse.version` in `gradle.properties` and push to `main`. The
`Build & Release` GitHub Action (`.github/workflows/release.yml`) builds and tests, updates the
version in the README and this guide, tags the commit, creates the GitHub release and starts the
JitPack build (`jitpack.yml` holds JitPack's steps). Pushes that keep the version just build and test.

**Try changes in another project before releasing:** publish to your machine with

```sh
./gradlew -p build-logic publishToMavenLocal
./gradlew :lenspulse:publishToMavenLocal :lenspulse-okhttp:publishToMavenLocal \
          :lenspulse-noop:publishToMavenLocal :lenspulse-okhttp-noop:publishToMavenLocal
```

then use `mavenLocal()` as the repository, `com.ravi.lenspulse:<name>:<version>` as coordinates and
`id("com.ravi.lenspulse")` as the plugin.

**Keep the no-op API in sync:** `lenspulse-noop` must expose exactly the same API as `lenspulse`.
When you change something public in `LensPulse.kt` or `LensPulseInterceptor`, add the same
signature with an empty body to the no-op version. `LensPulseConfig` is shared source, so nothing
to do there. `./gradlew checkNoopApi` compares the compiled classes and fails on any difference;
it also runs before every publish.

**Keep the agent skill in step:** `plugins/lenspulse/skills/lenspulse-setup/SKILL.md` tells coding
agents how to set LensPulse up (`llms.txt` points other agents to it). When setup steps, requirements
or public API change, update it too. Its version numbers are bumped by the release action like the
docs'.

**Repository layout:**

| Path | |
|---|---|
| `lenspulse/` | The library |
| `lenspulse-okhttp/` | OkHttp interceptor |
| `lenspulse-noop/`, `lenspulse-okhttp-noop/` | No-op versions |
| `build-logic/` | Gradle plugin (tracing, snippets, switch, no-op swap) |
| `plugins/lenspulse/`, `.claude-plugin/` | Agent skill + Claude Code plugin marketplace |
| `llms.txt` | Entry point for AI agents |
| `jitpack.yml` | How JitPack builds a tag |
| `app/` | Sample app |
