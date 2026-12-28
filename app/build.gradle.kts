plugins { id("com.android.application") version "9.5.3" }

android {
    namespace = "net.ryuya_dev.galaxydownmixervector"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "net.ryuya_dev.galaxydownmixervector"
        minSdk = 31
        targetSdk = 37
        versionCode = 22
        versionName = "0.3.18"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            // 実機 Galaxy (64bit arm64-v8a) 専用のため libdexkit.so 等の不要 ABI を除外
            abiFilters += "arm64-v8a"
        }
    }
    buildFeatures { buildConfig = true }
    androidResources {
        // 自アプリが提供する10ロケールのみ保持
        localeFilters += listOf("en", "ja", "ko", "zh-rCN", "zh-rTW", "ru", "pt-rBR", "in", "tr", "es")
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            vcsInfo { include = false }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        jniLibs {
            // Xposed/Vector ロードおよび 16KiB アライメント維持のため非圧縮 STORED 配置を維持
            useLegacyPackaging = false
        }
        resources {
            // libxposed メタデータ (META-INF/xposed/**) と assets/** 以外の不要メタデータを除外
            excludes += listOf(
                "DebugProbesKt.bin",
                "kotlin/**",
                "META-INF/*.version",
                "META-INF/androidx/**",
                "META-INF/services/kotlinx.*",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module",
                "kotlin-tooling-metadata.json",
                "META-INF/com/android/build/gradle/app-metadata.properties",
            )
        }
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    implementation("dev.ryuya.xposedkit:xposed-runtime-kit:0.2.2")
    implementation("com.google.android.material:material:1.14.0")
    implementation("org.luckypray:dexkit:2.3.1")
    testImplementation("io.github.libxposed:api:102.0.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
