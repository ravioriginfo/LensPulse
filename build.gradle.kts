// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.ow2.asm:asm:9.8") } // checkNoopApi reads compiled classes
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
}

// Coordinates. Locally: com.ravi.lenspulse:<module>:<lensPulse.version>. On JitPack (it sets JITPACK,
// GROUP, ARTIFACT, VERSION): com.github.<user>.<repo>:<module>:<tag>, so the POMs' links between
// modules point at what JitPack actually serves.
val onJitPack = providers.environmentVariable("JITPACK").orNull == "true"
val lensPulseGroup =
    if (onJitPack) providers.environmentVariable("GROUP").get() + "." + providers.environmentVariable("ARTIFACT").get()
    else "com.ravi.lenspulse"
val lensPulseVersion =
    if (onJitPack) providers.environmentVariable("VERSION").get()
    else providers.gradleProperty("lensPulse.version").get()

allprojects {
    group = lensPulseGroup
    version = lensPulseVersion
}

// ---------------------------------------------------------------------------------------------
// API parity: lenspulse-noop / lenspulse-okhttp-noop are swapped in by the plugin when an app's
// ENABLE_CODE_LENSPULSE is false, so they must expose exactly the API apps compile against.
// Compares the compiled release classes (what an app really links), so @JvmOverloads, defaults,
// constructors and static-ness all count. Runs before every publish and on `check`.
// ---------------------------------------------------------------------------------------------
val noopPairs = listOf(":lenspulse" to ":lenspulse-noop", ":lenspulse-okhttp" to ":lenspulse-okhttp-noop")

val checkNoopApi = tasks.register("checkNoopApi") {
    group = "verification"
    description = "Fails when a no-op library's public API differs from the real library's."

    val aars = noopPairs.map { (real, noop) ->
        dependsOn("$real:bundleReleaseAar", "$noop:bundleReleaseAar")
        val r = project(real)
        val n = project(noop)
        r.layout.buildDirectory.file("outputs/aar/${r.name}-release.aar").get().asFile to
            n.layout.buildDirectory.file("outputs/aar/${n.name}-release.aar").get().asFile
    }
    aars.forEach { (r, n) -> inputs.file(r); inputs.file(n) }
    val report = layout.buildDirectory.file("reports/noop-api/ok.txt")
    outputs.file(report)

    // App-facing API: must match the real library member for member.
    val exact = setOf(
        "com/ravi/lenspulse/LensPulse",
        "com/ravi/lenspulse/LensPulseConfig",
        "com/ravi/lenspulse/LensPulseConfig\$Builder",
        "com/ravi/lenspulse/LensPulseAvailability",
        "com/ravi/lenspulse/LensTrace",
        "com/ravi/lenspulse/okhttp/LensPulseInterceptor",
        "com/ravi/lenspulse/okhttp/LensPulseInterceptor\$Companion",
    )
    // Only called by traced bytecode: the no-op needs these and must not add anything new.
    val subset = mapOf(
        "com/ravi/lenspulse/trace/PulseTrace" to setOf(
            "static enter(Ljava/lang/String;Ljava/lang/String;)V",
            "static exit(Ljava/lang/String;Ljava/lang/String;)V",
            "static getActive()Z",
        ),
    )

    doLast {
        // Everything is local so the configuration cache can serialize this action.
        fun visible(access: Int, name: String) =
            access and (org.objectweb.asm.Opcodes.ACC_PUBLIC or org.objectweb.asm.Opcodes.ACC_PROTECTED) != 0 &&
                access and org.objectweb.asm.Opcodes.ACC_SYNTHETIC == 0 &&
                '$' !in name // Kotlin `internal` (name$module), access$…, …$default, …$annotations

        fun api(aar: File): Map<String, Set<String>> {
            val out = sortedMapOf<String, Set<String>>()
            java.util.zip.ZipFile(aar).use { zip ->
                val entry = zip.getEntry("classes.jar") ?: throw GradleException("no classes.jar in $aar")
                java.util.zip.ZipInputStream(zip.getInputStream(entry)).use { jar ->
                    while (true) {
                        val e = jar.nextEntry ?: break
                        if (!e.name.endsWith(".class")) continue
                        val reader = org.objectweb.asm.ClassReader(jar.readBytes())
                        if (reader.access and org.objectweb.asm.Opcodes.ACC_PUBLIC == 0) continue
                        val members = sortedSetOf<String>()
                        members += "extends " + reader.superName + " " + reader.interfaces.sorted().joinToString(",")
                        reader.accept(object : org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                            override fun visitMethod(
                                access: Int, name: String, desc: String, sig: String?, ex: Array<out String>?,
                            ): org.objectweb.asm.MethodVisitor? {
                                if (visible(access, name)) {
                                    val st = if (access and org.objectweb.asm.Opcodes.ACC_STATIC != 0) "static " else ""
                                    members += st + name + desc
                                }
                                return null
                            }

                            override fun visitField(
                                access: Int, name: String, desc: String, sig: String?, value: Any?,
                            ): org.objectweb.asm.FieldVisitor? {
                                if (visible(access, name)) members += "field $name:$desc"
                                return null
                            }
                        }, org.objectweb.asm.ClassReader.SKIP_CODE or org.objectweb.asm.ClassReader.SKIP_DEBUG)
                        out[reader.className] = members
                    }
                }
            }
            return out
        }

        val problems = mutableListOf<String>()
        for ((realAar, noopAar) in aars) {
            val real = api(realAar)
            val noop = api(noopAar)
            for (cls in exact) {
                val r = real[cls] ?: continue // class belongs to the other library
                val n = noop[cls]
                if (n == null) {
                    problems += "$cls: missing from ${noopAar.name}"
                    continue
                }
                (r - n).forEach { problems += "$cls: missing in no-op  -> $it" }
                (n - r).forEach { problems += "$cls: extra in no-op    -> $it" }
            }
            for ((cls, required) in subset) {
                val n = noop[cls] ?: continue
                val r = real[cls].orEmpty()
                (required - n).forEach { problems += "$cls: missing in no-op  -> $it" }
                (n - r).filterNot { it.startsWith("extends ") }.forEach { problems += "$cls: extra in no-op    -> $it" }
            }
            (noop.keys - exact - subset.keys).forEach { problems += "$it: public in no-op but not part of the checked API" }
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "No-op API differs from the real library (apps would break when ENABLE_CODE_LENSPULSE flips):\n  " +
                    problems.joinToString("\n  ")
            )
        }
        report.get().asFile.apply { parentFile.mkdirs() }.writeText("no-op API matches\n")
    }
}

subprojects {
    if (path in noopPairs.flatMap { listOf(it.first, it.second) }) {
        tasks.matching { it.name == "check" || it.name.startsWith("publish") }.configureEach { dependsOn(checkNoopApi) }
    }
}
