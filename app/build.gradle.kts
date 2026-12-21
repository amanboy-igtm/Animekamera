plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "uz.anime"
    compileSdk = 35
    defaultConfig { applicationId = "uz.anime"; minSdk = 29; targetSdk = 35; versionCode = 2; versionName = "1.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    val m3 = "1.5.1"
    implementation("androidx.media3:media3-transformer:$m3")
    implementation("androidx.media3:media3-effect:$m3")
    implementation("androidx.media3:media3-common:$m3")
    implementation("androidx.activity:activity-ktx:1.9.3")
}
