plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "com.ravi.lenspulse.okhttp"
    compileSdk {
        version = release(36)
    }
    defaultConfig {
        minSdk = 26
    }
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
    api(project(":lenspulse"))
    api(libs.okhttp)
}

// ./gradlew publishToMavenLocal -> ~/.m2/repository/com/ravi/lenspulse/lenspulse-okhttp/<version>
publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "lenspulse-okhttp"
            afterEvaluate { from(components["release"]) }
        }
    }
}
