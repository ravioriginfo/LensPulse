---
name: lenspulse-setup
description: Add LensPulse to an Android app — the on-device debug viewer (floating bubble with logcat, crashes, ANRs, screens, taps, network calls and a code-flow tree). Use when the user asks to add, install, integrate, wire up, set up or remove LensPulse, or wants an in-app log / network / crash viewer bubble for their Android project. Handles Kotlin and Groovy Gradle scripts, version catalogs, Application class, OkHttp/Retrofit interceptor, the Gradle plugin and the ENABLE_CODE_LENSPULSE switch.
---

# Add LensPulse to an Android project

LensPulse version to use: **0.1.4**. All artifacts are on JitPack as
`com.github.ravioriginfo.LensPulse:<artifact>:<version>`; the Gradle plugin id is
`com.github.ravioriginfo.LensPulse`. Full reference:
https://github.com/ravioriginfo/LensPulse/blob/main/docs/GUIDE.md

Work through the steps in order. Edit the project's existing files in their own style (Kotlin DSL vs
Groovy, version catalog vs literal coordinates). Never remove or reorder what's already there.

## 1. Inspect the project

Find, before changing anything:

- `settings.gradle.kts` / `settings.gradle` — `pluginManagement` and `dependencyResolutionManagement`
  blocks. Older projects keep repositories in the root `build.gradle(.kts)` under
  `allprojects { repositories { … } }` or `buildscript { repositories { … } }`.
- The **app module**: the module applying `com.android.application` (or `alias(libs.plugins.android.application)`).
  Usually `app/`, not always.
- Whether `gradle/libs.versions.toml` exists and the app's dependencies use `libs.…` aliases.
- AGP version, `compileSdk`, `minSdk` (module script, catalog, or convention plugins in `build-logic/`/`buildSrc/`).
- The `Application` subclass: `android:name` on `<application>` in the app's `AndroidManifest.xml`.
  Note whether it's Kotlin or Java.
- Network stack: search for `OkHttpClient.Builder`, `okhttp3`, `retrofit2`, `io.ktor`, `com.android.volley`,
  `HttpURLConnection`.
- Other Android modules (`com.android.library`) with the app's own code.
- Whether LensPulse is already present (`lenspulse`, `ENABLE_CODE_LENSPULSE`). If so, fix or update
  what exists instead of adding a second copy.

## 2. Check requirements

LensPulse needs **minSdk 26+, compileSdk 36+, Android Gradle Plugin 9.5+**.

If the project is below any of these, **stop and tell the user** which value is too low. Don't bump
AGP, Gradle, compileSdk or minSdk on your own — those changes ripple through the whole project. Continue
only if the user asks you to upgrade.

## 3. Choose what to add ("detect and decide")

| Piece | Add when | Gives |
|---|---|---|
| Core library `lenspulse` | Always (unless `lenspulse-okhttp` is added, which includes it) | Bubble, Timeline, Sessions, Insights |
| `lenspulse-okhttp` + `LensPulseInterceptor` | The app uses OkHttp or Retrofit | Network tab |
| Gradle plugin | By default, in the app module | Flow tab, and switch `false` strips LensPulse from the APK |
| Plugin in library modules | Feature modules hold real app code | Their functions in the Flow tab |
| `AppSwitch.ENABLE_CODE_LENSPULSE` | Always | One place to turn it off |

Only ask the user when it's genuinely unclear (e.g. a dozen library modules — ask which to trace;
or they said "minimal"). Otherwise just do it and report.

## 4. Repositories

Add JitPack **last** in both blocks of `settings.gradle(.kts)` (keep existing repos):

```kotlin
// settings.gradle.kts
pluginManagement {
    repositories {
        // …existing…
        maven("https://jitpack.io")
    }
}
dependencyResolutionManagement {
    repositories {
        // …existing…
        maven("https://jitpack.io")
    }
}
```

Groovy: `maven { url 'https://jitpack.io' }`.
If the project uses root `allprojects { repositories {} }` instead, add it there (for dependencies)
and in `pluginManagement` (for the plugin). Skip `pluginManagement` if you won't add the plugin.

## 5. Dependency

Pick `lenspulse-okhttp` if OkHttp/Retrofit is used, otherwise `lenspulse`. Add it to the **app** module.

```kotlin
// app/build.gradle.kts
dependencies {
    implementation("com.github.ravioriginfo.LensPulse:lenspulse-okhttp:0.1.4")   // or :lenspulse:
}
```

Groovy: `implementation 'com.github.ravioriginfo.LensPulse:lenspulse-okhttp:0.1.4'`.

With a version catalog, follow its style instead:

```toml
[versions]
lenspulse = "0.1.4"

[libraries]
lenspulse = { module = "com.github.ravioriginfo.LensPulse:lenspulse", version.ref = "lenspulse" }
lenspulse-okhttp = { module = "com.github.ravioriginfo.LensPulse:lenspulse-okhttp", version.ref = "lenspulse" }

[plugins]
lenspulse = { id = "com.github.ravioriginfo.LensPulse", version.ref = "lenspulse" }
```

then `implementation(libs.lenspulse.okhttp)` and `alias(libs.plugins.lenspulse)`.

Library modules that call `LensPulse.stage()`/`event()` need the dependency too (`implementation`
or `compileOnly`); otherwise only the app module needs it.

## 6. Gradle plugin

In the app module's `plugins {}` block, after the Android plugin:

```kotlin
plugins {
    id("com.android.application")
    id("com.github.ravioriginfo.LensPulse") version "0.1.4"
}
```

Groovy: `id 'com.github.ravioriginfo.LensPulse' version '0.1.4'`.

- If the root `build.gradle(.kts)` declares plugins with `apply false`, you may declare it there with
  `version … apply false` and use `id("com.github.ravioriginfo.LensPulse")` without a version in modules.
- For library modules to trace, add the same plugin line in their `plugins {}` block.
- The plugin **must** be in the app module for the switch to strip LensPulse when `false`.
- Options (only if the user asks): `lensPulse { tracePackages.add("…"); excludes.add("…"); variants.addAll("debug") }`.

## 7. Switch and install

Declare the switch **once per project**, in the app module's sources, with a **literal** `true`/`false`
(the plugin finds it by text; `BuildConfig.DEBUG` or any expression is not recognised and counts as on).
Put it in the same file as the `Application` class, or next to it.

Kotlin:

```kotlin
import com.ravi.lenspulse.LensPulse

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        LensPulse.install(this, AppSwitch.ENABLE_CODE_LENSPULSE)
        // …existing code after it…
    }
}

object AppSwitch {
    const val ENABLE_CODE_LENSPULSE = true   // false = LensPulse off and removed from the APK
}
```

Java:

```java
import com.ravi.lenspulse.LensPulse;

public class App extends Application {
    @Override public void onCreate() {
        super.onCreate();
        LensPulse.install(this, AppSwitch.ENABLE_CODE_LENSPULSE);
    }
}

public final class AppSwitch {
    public static final boolean ENABLE_CODE_LENSPULSE = true;
}
```

- Call `install` **right after `super.onCreate()`**, before other SDK init, so crashes during startup are caught.
- If there's no `Application` class, create one in the app's main package and register it:
  `<application android:name=".App" …>`. If `android:name` is already set (e.g. a Hilt
  `@HiltAndroidApp` class or a library Application), edit that class; don't replace it.
- Optional config, only if requested:
  `LensPulse.install(this, AppSwitch.ENABLE_CODE_LENSPULSE, LensPulseConfig.Builder().logcatMinLevel(Log.INFO).shakeToToggle(true).build())`
  (`import com.ravi.lenspulse.LensPulseConfig`).

## 8. Network capture

For every `OkHttpClient.Builder()` that builds a client the app actually uses (including the one
passed to Retrofit, often in a DI module), add the interceptor alongside existing ones:

```kotlin
import com.ravi.lenspulse.okhttp.LensPulseInterceptor

OkHttpClient.Builder()
    // …existing interceptors…
    .addInterceptor(LensPulseInterceptor())
    .build()
```

Add it after auth/header interceptors so the recorded request shows the final headers.
`Authorization`, `Cookie`, `Set-Cookie`, `Proxy-Authorization` and `X-Api-Key` are redacted by default;
`LensPulseInterceptor(redactHeaders = setOf(…))` overrides that.

Not OkHttp (Ktor, Volley, `HttpURLConnection`)? Don't add `lenspulse-okhttp`; tell the user about
`LensPulse.recordNetwork(method, url, code, durationMs, …)` and offer to wire it in.

## 9. Verify and report

1. Run `./gradlew :<app-module>:assembleDebug` (`gradlew.bat` on Windows). Fix what you broke.
2. If resolution fails: JitPack missing from the right block (`dependencyResolutionManagement` for
   libraries, `pluginManagement` for the plugin), or the version isn't built yet — see
   https://jitpack.io/#ravioriginfo/LensPulse.
3. Tell the user, briefly:
   - which files changed and which pieces were added (core / okhttp / plugin / modules);
   - run the app and tap the floating bubble;
   - set `ENABLE_CODE_LENSPULSE = false` before shipping: with it on and the plugin applied,
     short snippets of their source code are packed into the APK.

## Don'ts

- Don't upgrade AGP, Gradle, Kotlin, compileSdk or minSdk without being asked.
- Don't remove existing repositories, interceptors, plugins or Application code.
- Don't declare `ENABLE_CODE_LENSPULSE` twice or derive it from `BuildConfig`.
- Don't add `lenspulse-noop` yourself — the plugin swaps it in when the switch is `false`.
- Don't use `mavenLocal()` / `com.ravi.lenspulse:*` coordinates; those are only for developing LensPulse itself.

## Removing LensPulse

Reverse the steps: drop the dependency, plugin, interceptor, `install` call and `AppSwitch`
(if nothing else uses it). Leave JitPack in place if other dependencies come from it.
