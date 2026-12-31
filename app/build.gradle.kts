plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val releaseKeystorePath = System.getenv("QIANQIAN_KEYSTORE_PATH")

android {
    namespace = "com.qianqian.player"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.qianqian.player"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "1.0.9.1"
    }
    signingConfigs {
        create("qianqianRelease") {
            if (!releaseKeystorePath.isNullOrBlank()) {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("QIANQIAN_STORE_PASSWORD")
                keyAlias = System.getenv("QIANQIAN_KEY_ALIAS")
                keyPassword = System.getenv("QIANQIAN_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("debug") {
            if (!releaseKeystorePath.isNullOrBlank()) signingConfig = signingConfigs.getByName("qianqianRelease")
        }
        getByName("release") {
            isMinifyEnabled = false
            if (!releaseKeystorePath.isNullOrBlank()) signingConfig = signingConfigs.getByName("qianqianRelease")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // Keep the workaround while validating the Compose compiler upgrade.
        freeCompilerArgs += listOf("-Xno-optimize")
    }
    buildFeatures { compose = true }
}
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.03.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.github.adonai:jaudiotagger-android:2.3.15")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
