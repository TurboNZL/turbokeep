plugins {
    id("com.android.application") version "9.5.3"
    kotlin("plugin.compose") version "2.4.21"
}

// the TurboSuite key when CI has it (as apps/android), else the public debug key
val suiteKeystore: String? = System.getenv("ANDROID_KEYSTORE_PATH")

android {
    namespace = "nz.turbo.keep"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        // a test app beside the real one (turbonzl.turbokeep.android) until it can replace it
        applicationId = "turbonzl.turbokeep.compose"
        minSdk = 29
        targetSdk = 36
        versionCode = (findProperty("build") as String?)?.toInt() ?: 1
        versionName = "compose-${versionCode}"
    }
    signingConfigs {
        if (suiteKeystore != null) create("suite") {
            storeFile = file(suiteKeystore)
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (suiteKeystore != null) "suite" else "debug")
        }
    }
}

dependencies {
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.ui:ui:1.13.0")
    implementation("org.jetbrains.compose.animation:animation:1.13.0")
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}

// the server test talks to a real TurboKeep when TK_SERVER says where one is
tasks.withType<Test>().configureEach {
    testLogging { events("passed", "skipped", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    outputs.upToDateWhen { false }
}
