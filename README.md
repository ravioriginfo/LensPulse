# LensPulse

An on-device developer lens for Android apps. A floating bubble opens a panel that shows what
your app is doing — logcat, crashes, screens, taps, network calls, ANRs and the code that ran —
in one timeline, right on the phone.

| Tab | What it shows | Needs |
|---|---|---|
| **Flow** | The functions of your own code that ran, as a call tree, with a code snippet for each | Gradle plugin |
| **Timeline** | Logcat, lifecycle, taps, stages, events, network and crashes in time order | — |
| **Network** | Every HTTP call with headers and bodies | OkHttp interceptor |
| **Sessions** | Past app runs (last 10 by default), each reopenable | — |
| **Insights** | Crashes, ANRs, freezes, slow and failed calls, summarised | — |

---

## Requirements

- `minSdk` 27 or higher
- Android Gradle Plugin 9.5.x (the plugin is built against 9.5.3)
- OkHttp 4.x if you use the network interceptor

---

## 1. Get LensPulse

Two ways. Use **JitPack** to add LensPulse to any project on any machine; use **Maven local** while
you're changing LensPulse itself.

### Option A: JitPack

JitPack builds LensPulse from the GitHub repo the first time someone asks for a version
(`jitpack.yml` holds the build steps). Coordinates are `com.github.ravioriginfo.LensPulse:<module>:<tag>`,
for example `com.github.ravioriginfo.LensPulse:lenspulse:0.1.0`.

To release a version, push a tag; JitPack builds it on first request:

```sh
git tag 0.1.0 && git push origin 0.1.0
```

Build logs: `https://jitpack.io/#ravioriginfo/LensPulse`.

In the app's **`settings.gradle.kts`**:

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven("https://jitpack.io")
    }
    // JitPack doesn't serve Gradle plugin markers, so point the plugin id at its module.
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "com.ravi.lenspulse") {
                useModule("com.github.ravioriginfo.LensPulse:lenspulse-gradle-plugin:${requested.version}")
            }
        }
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

In **`app/build.gradle.kts`**:

```kotlin
plugins {
    id("com.android.application")
    id("com.ravi.lenspulse") version "0.1.0"   // the tag
}

dependencies {
    implementation("com.github.ravioriginfo.LensPulse:lenspulse:0.1.0")
    implementation("com.github.ravioriginfo.LensPulse:lenspulse-okhttp:0.1.0") // only if you use OkHttp / Retrofit
}
```

Then continue with [your `Application`](#your-application). The plugin's switch and no-op swap work
the same with JitPack coordinates.

### Option B: Maven local

Publish to `~/.m2` from this repo, once and again after every change:

```sh
./gradlew -p build-logic publishToMavenLocal
./gradlew :lenspulse:publishToMavenLocal :lenspulse-okhttp:publishToMavenLocal \
          :lenspulse-noop:publishToMavenLocal :lenspulse-okhttp-noop:publishToMavenLocal
```

This publishes, under group `com.ravi.lenspulse`:

| Artifact | What it is |
|---|---|
| `lenspulse` | The library |
| `lenspulse-okhttp` | OkHttp interceptor for the Network tab (pulls in `lenspulse`) |
| `lenspulse-noop`, `lenspulse-okhttp-noop` | Empty twins used when LensPulse is switched off (see [The switch](#3-the-switch)) |
| `lenspulse-gradle-plugin` + plugin id `com.ravi.lenspulse` | Code-flow tracing and code snippets |

The version comes from `lensPulse.version` in this repo's `gradle.properties` (currently `0.1.0`).
Publishing fails if the no-op API has drifted from the real one — see [Changing the API](#changing-the-lenspulse-api).

---

## 2. Add it to your app (Maven local)

If you used JitPack above, skip to [your `Application`](#your-application).

**`settings.gradle.kts`** — add `mavenLocal()` to both repository blocks:

```kotlin
pluginManagement {
    repositories {
        mavenLocal()
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenLocal()
        google()
        mavenCentral()
    }
}
```

**`app/build.gradle.kts`**:

```kotlin
plugins {
    id("com.android.application")
    id("com.ravi.lenspulse") version "0.1.0"
}

dependencies {
    implementation("com.ravi.lenspulse:lenspulse:0.1.0")
    implementation("com.ravi.lenspulse:lenspulse-okhttp:0.1.0") // only if you use OkHttp / Retrofit
}
```

### Your Application

Define the switch and install as early as possible
(crash capture starts here):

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

**Your OkHttp client** (Retrofit uses this too):

```kotlin
val client = OkHttpClient.Builder()
    .addInterceptor(LensPulseInterceptor())
    .build()
```

Run the app and tap the bubble. That's the whole integration.

---

## 3. The switch

`ENABLE_CODE_LENSPULSE` is one constant in **your app** that controls everything, the same for
debug and release builds. Flip it and rebuild.

| | `true` | `false` |
|---|---|---|
| `LensPulse.install()` | Starts LensPulse | Does nothing |
| Gradle plugin | Traces your code and packs code snippets | Skips both |
| Dependencies | Real `lenspulse` libraries | Swapped for `lenspulse-noop` automatically |
| APK | Contains LensPulse | **No LensPulse code, resources or snippets** |

With `false` you don't change any code: calls like `LensPulse.stage()` and `LensPulseInterceptor()`
still compile and just do nothing.

How the plugin finds it: it scans your module's `src/` (then the rest of the project) for
`ENABLE_CODE_LENSPULSE = true|false`. Rules:

- Write the value as a literal `true` or `false`. `= BuildConfig.DEBUG` isn't recognised; the plugin
  then treats LensPulse as on.
- Declare it once per project.
- Apply the plugin in the **app** module — that's where the no-op swap happens. Without the plugin
  you always get the real library.
- The switch is per project, not per build type: one value applies to debug and release alike.

---

## Using it

- **Bubble** — tap to open the panel; it floats over your own activities (no overlay permission).
- **Shake to toggle** — with `.shakeToToggle(true)`, shaking the phone turns capture on/off.
- **Open from code** — `LensPulse.open(context)`.

Mark your own milestones and breadcrumbs:

```kotlin
LensPulse.stage("checkout_started")                       // section header in the timeline
LensPulse.event("added_to_cart", mapOf("sku" to sku))    // breadcrumb with properties
val feed = LensPulse.trace("loadFeed") { repo.load() }   // trace a block by hand
```

### API

| Call | Purpose |
|---|---|
| `install(app, enabled, config = default)` | Start LensPulse. `enabled` is your switch |
| `stage(name)` | Milestone, shown as a section header |
| `event(name, props)` | Custom breadcrumb |
| `trace(name) { … }` | Trace a block manually (without the plugin) |
| `recordNetwork(method, url, code, durationMs, …)` | Record a call from a non-OkHttp client (Ktor, Volley, `HttpURLConnection`) |
| `open(context)` | Open the LensPulse screen |
| `showBubble()` / `hideBubble()` | Show or hide the bubble |
| `setEnabled(context, on)` / `isEnabled()` | Turn capture on/off at runtime (remembered across launches) |
| `isAvailable()` | Whether LensPulse is installed in this run |

### Configuration

```kotlin
LensPulse.install(
    this,
    AppSwitch.ENABLE_CODE_LENSPULSE,
    LensPulseConfig.Builder()
        .logcatMinLevel(Log.INFO)
        .shakeToToggle(true)
        .appPackages("com.myapp")   // stack frames highlighted as "your code"
        .build(),
)
```

| Option | Default | |
|---|---|---|
| `enabledByDefault(Boolean)` | `true` | Whether capture starts on (a shake / `setEnabled` choice is remembered) |
| `availability(…)` | `DEBUG_ONLY` | `NEVER` turns LensPulse off even when the switch is on |
| `logcat(Boolean)` / `logcatMinLevel(Int)` | `true` / `Log.DEBUG` | Capture logcat from your process |
| `crashes(Boolean)` | `true` | Capture uncaught exceptions |
| `lifecycle(Boolean)` | `true` | Activity / fragment screens |
| `taps(Boolean)` | `true` | Taps on views |
| `anr(Boolean)` / `anrThresholdMs` / `freezeThresholdMs` | `true` / 5000 / 1000 | Main-thread hangs |
| `exitReasons(Boolean)` | `true` | Why the previous run ended |
| `codeFlow(Boolean)` / `traceDepth(Int)` | `true` / 6 | Flow tab recording and its call depth (1–16) |
| `maxEntries(Int)` | 5000 | Entries kept per session |
| `keepSessions(Int)` | 10 | Past sessions kept on disk |
| `showBubble(Boolean)` | `true` | Show the floating bubble |
| `shakeToToggle(Boolean)` | `false` | Shake the phone to turn capture on/off |
| `appPackages(vararg String)` | app package | Packages counted as "your code" |

### Gradle plugin options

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
- Getters, setters, `toString`/`equals`/`hashCode`, drawing and touch callbacks are skipped
  automatically to keep the flow readable.

---

## Multi-module apps

Apply the plugin in every module whose code you want in the Flow tab:

```kotlin
// feature/cart/build.gradle.kts
plugins {
    id("com.android.library")
    id("com.ravi.lenspulse") version "0.1.0"
}
```

Each module packs its own snippets (`assets/lenspulse/code-index/<module>.txt`) and the app loads
them all. Library modules follow the app's `ENABLE_CODE_LENSPULSE` too.

---

## Good to know

- **Source code goes into the APK.** With the switch on, the plugin packs short snippets of your
  functions into the APK so the Flow tab can show them. Don't ship a switched-on build to users.
- **Network bodies are kept.** Text bodies up to 250 KB are recorded. `Authorization`, `Cookie`,
  `Set-Cookie`, `Proxy-Authorization` and `X-Api-Key` headers are redacted; pass your own set with
  `LensPulseInterceptor(redactHeaders = setOf(…))`.
- **Build cost** is small: tracing uses AGP's incremental class transform, and the snippet index
  only re-reads changed files.
- **Tracing cost at runtime**: every traced function records entry and exit. If a hot loop calls
  your own small functions, add its package to `excludes`.
- **Snippets are best-effort.** They are cut from source text (max 24 lines per function). Unusual
  formatting can shorten or hide one; tracing itself is unaffected.

---

## Troubleshooting

| Symptom | Check |
|---|---|
| No bubble | Is `ENABLE_CODE_LENSPULSE = true`? Is `install()` in `Application.onCreate()` and the `Application` registered in the manifest? Did you shake it off? |
| Plugin `com.ravi.lenspulse` not found | Maven local: `mavenLocal()` in `pluginManagement.repositories`, and the plugin published (`./gradlew -p build-logic publishToMavenLocal`). JitPack: the `eachPlugin { useModule(…) }` block, and the tag's build green on jitpack.io |
| JitPack: dependency not found | Open `https://jitpack.io/#ravioriginfo/LensPulse`, pick the tag and read the build log |
| Flow tab empty / no snippets | Plugin applied to that module? Package inside `tracePackages`? Variant excluded by `variants`? |
| Network tab empty | `LensPulseInterceptor()` added to the client that actually makes the calls |
| Switch is `false` but LensPulse is still in the APK | Plugin applied to the **app** module? Value written as a literal `false`? |
| See which library was picked | `./gradlew :app:dependencies --configuration debugRuntimeClasspath` — look for `lenspulse -> lenspulse-noop` |

---

## Changing the LensPulse API

`lenspulse-noop` must expose exactly the same API as `lenspulse`, or apps break when they flip the
switch. When you add or change something public:

- In `LensPulse.kt` → add the same signature with an empty body to
  `lenspulse-noop/src/main/java/com/ravi/lenspulse/LensPulse.kt`.
- In `LensPulseInterceptor` → the same in `lenspulse-okhttp-noop`.
- In `LensPulseConfig` → nothing to do; both libraries compile the same file from
  `lenspulse/src/shared/java`.

`./gradlew checkNoopApi` compares the compiled classes and fails on any difference. It also runs
before every publish.

## Repository layout

| Path | |
|---|---|
| `lenspulse/` | The library |
| `lenspulse-okhttp/` | OkHttp interceptor |
| `lenspulse-noop/`, `lenspulse-okhttp-noop/` | No-op twins |
| `jitpack.yml` | How JitPack builds and publishes a tag |
| `build-logic/` | Gradle plugin (tracing, snippet index, switch, no-op swap) |
| `app/` | Sample app |
