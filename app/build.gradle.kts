import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.xingxuan.tv"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.xingxuan.tv"
        minSdk = 23          // 兼容 Android 6.0+ 电视；API < 26 自动回退非可变字体与旧式安装器
        targetSdk = 35
        // tools/release.sh bumps these; a GitHub Release tagged v<versionName> is what installed copies update to.
        versionCode = 13
        versionName = "1.7.1"
        // TV boxes are ARM; the 友盟 SDK would otherwise add x86 / x86_64 native libraries too.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
        // 友盟+ U-App: analytics.properties, not committed. Without it the build collects nothing.
        val um = Properties().apply { rootProject.file("analytics.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        buildConfigField("String", "UMENG_APPKEY", "\"${um.getProperty("umengAppKey", "")}\"")
        buildConfigField("String", "UMENG_CHANNEL", "\"${um.getProperty("umengChannel", "github")}\"")
    }

    // Self-update needs every release signed with the same key. keystore.properties (not committed) names it:
    //   storeFile=/path/to/xingxuan-release.jks  storePassword=…  keyAlias=…  keyPassword=…
    // Without that file release builds fall back to this machine's debug key.
    val keystoreProps = rootProject.file("keystore.properties")
    signingConfigs {
        if (keystoreProps.exists()) create("release") {
            val p = Properties().apply { keystoreProps.inputStream().use { load(it) } }
            storeFile = file(p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    androidResources {
        noCompress += listOf("jpg", "json")
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    // 2026.09.00 (Compose UI 1.12.1) 是最后一个支持 minSdk 23（Android 6.0）的 Compose BOM
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("com.google.zxing:core:3.5.4")

    // 友盟+ 统计 + U-APM 崩溃监控（统计关闭时都不初始化）
    implementation("com.umeng.umsdk:common:10.0.2")
    implementation("com.umeng.umsdk:asms:1.8.7.2")
    implementation("com.umeng.umsdk:apm:2.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
