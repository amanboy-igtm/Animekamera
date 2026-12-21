plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "uz.anime"
    compileSdk = 35
    defaultConfig { applicationId = "uz.anime"; minSdk = 29; targetSdk = 35; versionCode = 1; versionName = "0.1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    val cam = "1.4.2"
    for (m in listOf("core", "camera2", "lifecycle", "video", "view"))
        implementation("androidx.camera:camera-$m:$cam")
    implementation("androidx.camera.media3:media3-effect:1.0.0-alpha04")
    implementation("androidx.media3:media3-effect:1.5.1")
    implementation("androidx.media3:media3-common:1.5.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
}
