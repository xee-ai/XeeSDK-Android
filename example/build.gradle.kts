plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ai.xee.example"
    compileSdk = 36
    defaultConfig {
        applicationId = "ai.xee.example"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "XEE_KEY", "\"${providers.gradleProperty("xeeKey").getOrElse("xee_example")}\"")
        buildConfigField("String", "XEE_SERVER", "\"${providers.gradleProperty("xeeServer").getOrElse("http://10.0.2.2:8787")}\"")
        buildConfigField("boolean", "FAKE_BILLING", providers.gradleProperty("fakeBilling").getOrElse("true"))
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
}

dependencies {
    implementation(project(":xee"))
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
