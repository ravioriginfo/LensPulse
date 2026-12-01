plugins {
    alias(libs.plugins.android.application)
    // Code-flow tracing: injects PulseTrace.enter/exit into this app's own functions.
    id("com.ravi.lenspulse")
}

android {
    namespace = "com.ravi.lenspulse.sample"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "com.ravi.lenspulse.sample"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            // Sample only: sign release with the debug key so it can be installed to verify R8 + the runtime switch.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

lensPulse {
    // Defaults to the app namespace; listed here to show the knob.
    tracePackages.add("com.ravi.lenspulse.sample")
}

dependencies {
    implementation(project(":lenspulse"))
    implementation(project(":lenspulse-okhttp"))
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.material)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
