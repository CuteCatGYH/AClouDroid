plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.acloudroid.qwq"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.acloudroid.qwq"
        minSdk = 29
        targetSdk = 37
        versionCode = 11
        versionName = "0.3.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // 正式版启用 R8 代码压缩/混淆与资源压缩（debug 保持不裁剪，便于调试）
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 正式版在桌面上显示的名字
            resValue("string", "app_name", "AClouDroid")
            resValue("string", "calendar_account_type", "app.acloudroid.qwq.calendar")
            // 注意：不要在关闭 isMinifyEnabled 时单独加 optimization { packageScope = ... }，
            // 否则 R8 会把 kotlin.** / androidx.** 重打包成单字母包并触发 Room/WorkManager
            // IllegalAccessError 启动崩溃。当前已通过 isMinifyEnabled = true + proguard-rules.pro 启用完整优化。
        }

        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // 测试版在桌面上显示的名字（自动带上后缀，一眼区分）
            resValue("string", "app_name", "AClouDroid (Debug)")
            resValue("string", "calendar_account_type", "app.acloudroid.qwq.debug.calendar")
        }
    }
    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            isDefault = true
            buildConfigField("boolean", "ENABLE_SELF_UPDATE", "true")
            buildConfigField("String", "DISTRIBUTION_CHANNEL", "\"github\"")
        }
        create("fdroid") {
            dimension = "distribution"
            buildConfigField("boolean", "ENABLE_SELF_UPDATE", "false")
            buildConfigField("String", "DISTRIBUTION_CHANNEL", "\"fdroid\"")
        }
    }

    // 默认会把 4 个 ABI（arm64-v8a / armeabi-v7a / x86 / x86_64）的原生库
    // （ONNX Runtime 与 Go 核心 icloudcore）全部打进同一个 APK，导致单个包超过 300 MB，
    // 但每台设备只会用到其中一份。这里按 ABI 拆分，每个架构独立出包，不再生成 universal APK：
    //   app-arm64-v8a-*.apk      约 150 MB（现代手机）
    //   app-armeabi-v7a-*.apk    约 140 MB（32 位旧设备）
    //   app-x86-*.apk / app-x86_64-*.apk（模拟器）
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            isUniversalApk = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        // P2-013: auth diagnostics are gated behind BuildConfig.DEBUG so the verbose cookie-probe
        // lines are compiled out of release builds entirely.
        buildConfig = true
        resValues = true
    }
}

// Assign unique versionCode per ABI split (baseVersionCode * 10 + abiOffset) so F-Droid,
// IzzyOnDroid, and Android upgrades cleanly distinguish arm64-v8a / armeabi-v7a / x86 / x86_64.
// e.g. base versionCode = 11 -> armeabi-v7a = 111, arm64-v8a = 112, x86 = 113, x86_64 = 114.
val abiVersionOffsets = mapOf(
    "armeabi-v7a" to 1,
    "arm64-v8a" to 2,
    "x86" to 3,
    "x86_64" to 4
)

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters
                .find { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }
                ?.identifier
            val abiOffset = abiVersionOffsets[abi]
            if (abiOffset != null) {
                val baseCode = output.versionCode.orNull ?: android.defaultConfig.versionCode ?: 1
                output.versionCode.set(baseCode * 10 + abiOffset)
            }
        }
    }
}

dependencies {
    implementation(files("libs/icloudcore.aar"))

    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.windowsizeclass)

    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.security.crypto)

    // Room
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    ksp(libs.androidx.room.compiler)

    // Paging 3
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    // Coil
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)

    // Media3
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)

    // WorkManager: keeps the month scan running while the app is backgrounded (P2-016).
    implementation(libs.androidx.work.runtime)
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // Shizuku: enables shell-level execution to register and set system cloud media providers
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    // Extended Icons
    implementation(libs.androidx.compose.material.icons.extended)

    // Miuix (HyperOS theme)
    implementation(libs.miuix.ui)
    implementation(libs.miuix.preference)
    implementation(libs.miuix.icons)
    implementation(libs.miuix.blur)

    implementation(libs.material.color.utilities)
    implementation(libs.onnxruntime.android)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    // Real org.json implementation for JVM unit tests. The android.jar stub throws on every
    // call in the local test runtime, so JSON-parsing logic (classifyCoreResponse) can only be
    // exercised against this.
    testImplementation(libs.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
