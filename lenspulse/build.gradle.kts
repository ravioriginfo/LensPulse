plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "com.ravi.lenspulse"
    compileSdk {
        version = release(36)
    }
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
    // LensPulseConfig & co. live here so lenspulse-noop compiles the exact same API.
    sourceSets.getByName("main").kotlin.srcDir("src/shared/java")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.material)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}

// ./gradlew publishToMavenLocal -> ~/.m2/repository/com/ravi/lenspulse/lenspulse/<version>
publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "lenspulse"
            afterEvaluate { from(components["release"]) }
        }
    }
}
