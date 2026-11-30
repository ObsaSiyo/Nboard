plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "t"
    compileSdk = 35
    defaultConfig { applicationId = "t.afsvc"; minSdk = 30; targetSdk = 35; versionCode = 1; versionName = "1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("androidx.autofill:autofill:1.1.0"); implementation("androidx.appcompat:appcompat:1.7.0") }
