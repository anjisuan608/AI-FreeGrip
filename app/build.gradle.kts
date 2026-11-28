plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.anjisuan608.hihonor.ai_freegrip"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "org.anjisuan608.hihonor.ai_freegrip"
        // API 36（Android 16）：实况通知（promoted ongoing）要求 36+，
        // 且与 SmartGrip SDK 1.0.0.302 的设备门槛（SDK_INT>=36）保持一致
        minSdk = 36
        targetSdk = 37
        versionCode = 111
        versionName = "1.1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        // 17 是 Android 官方支持的 Java 语言特性上限；
        // 不追 21/25：APK 跑在 ART 上由 D8 脱糖，且 Kotlin 2.2.10 的 jvmTarget 封顶 24。
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    // 荣耀 AI FreeGrip 握持检测能力
    implementation(libs.hihonor.smartgripkit)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}