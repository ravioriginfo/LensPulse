plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

// Same public API as :lenspulse with empty bodies. The LensPulse Gradle plugin swaps this in
// when the app's ENABLE_CODE_LENSPULSE is false, so the real library never reaches the APK.
android {
    namespace = "com.ravi.lenspulse.noop"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        minSdk = 27
    }
    sourceSets.getByName("main").kotlin.srcDir("../lenspulse/src/shared/java")
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "lenspulse-noop"
            afterEvaluate { from(components["release"]) }
        }
    }
}
