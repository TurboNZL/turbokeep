plugins { id("com.android.application"); kotlin("plugin.compose") }
android {
    namespace = "gallery"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { applicationId = "turbonzl.gallery"; minSdk = 29; targetSdk = 36 }
    flavorDimensions += "kit"
    productFlavors { create("before") { dimension = "kit"; applicationIdSuffix = ".before" }; create("after") { dimension = "kit"; applicationIdSuffix = ".after" } }
    buildTypes { release { signingConfig = signingConfigs.getByName("debug"); isMinifyEnabled = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt")) } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    "beforeImplementation"(project(":kitold"))
    "afterImplementation"(project(":kit"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.15.0")
}
