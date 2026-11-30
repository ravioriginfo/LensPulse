plugins {
    `java-gradle-plugin`
    `maven-publish` // with java-gradle-plugin: publishes the jar + the plugin marker for id("com.ravi.lenspulse")
}

// Same coordinates as the libraries (see the root build.gradle.kts): JitPack's when it builds us,
// otherwise com.ravi.lenspulse + lensPulse.version from the root gradle.properties.
val onJitPack = providers.environmentVariable("JITPACK").orNull == "true"
group = if (onJitPack) {
    providers.environmentVariable("GROUP").get() + "." + providers.environmentVariable("ARTIFACT").get()
} else {
    "com.ravi.lenspulse"
}
version = if (onJitPack) {
    providers.environmentVariable("VERSION").get()
} else {
    providers.fileContents(layout.projectDirectory.file("../gradle.properties")).asText.get()
        .lineSequence().map { it.trim() }.first { it.startsWith("lensPulse.version=") }
        .substringAfter('=').trim()
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    compileOnly("com.android.tools.build:gradle-api:9.5.3")
    compileOnly("org.ow2.asm:asm-commons:9.8")
    testImplementation("org.ow2.asm:asm-commons:9.8")
    testImplementation("junit:junit:4.13.2")
}

gradlePlugin {
    plugins {
        create("lensPulse") {
            id = "com.ravi.lenspulse"
            implementationClass = "com.ravi.lenspulse.plugin.LensPulsePlugin"
        }
        // On JitPack, also publish under the id JitPack can serve (com.github.<user>.<repo>), so apps
        // just write id("com.github.ravioriginfo.LensPulse") version "<tag>" with the jitpack.io repo.
        if (onJitPack) {
            create("lensPulseJitPack") {
                id = group.toString()
                implementationClass = "com.ravi.lenspulse.plugin.LensPulsePlugin"
            }
        }
    }
}

// The plugin jar is published as com.ravi.lenspulse:lenspulse-gradle-plugin (not "build-logic").
publishing {
    publications.withType<MavenPublication>().configureEach {
        if (name == "pluginMaven") artifactId = "lenspulse-gradle-plugin"
    }
}
