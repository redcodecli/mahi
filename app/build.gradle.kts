plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "ai.mahi.assistant"
    compileSdk = 35
    defaultConfig {
        applicationId = "ai.mahi.assistant"
        minSdk = 26          // Android 8.0
        targetSdk = 35       // runs on Android 8 ... 16
        versionCode = 34
        versionName = "2.41"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.08.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // v2.36: Camera Vision (in-app camera) and picture reading
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("com.alphacephei:vosk-android:0.3.75@aar")   // offline wake word
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    testImplementation("junit:junit:4.13.2")   // v2.21: JVM unit tests for the wake / sleep parser and the mode state machine
}

// CameraX pulls in appcompat, whose resources fail to process in the phone (Termux) build. The camera page does not use it, so leave it out.
configurations.all { exclude(group = "androidx.appcompat", module = "appcompat") }
