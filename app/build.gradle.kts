plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "jp.aperture.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "jp.aperture.launcher"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "0.4.2"
    }

    buildFeatures { compose = true }
    packaging.resources.pickFirsts += setOf("META-INF/LICENSE.md", "META-INF/CONTRIBUTORS.md")
    composeOptions { kotlinCompilerExtensionVersion = "1.5.15" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")
}

