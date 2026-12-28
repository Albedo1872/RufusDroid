plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.awan.sektor"
    compileSdk = 35

    val envNdkVersion = System.getenv("ANDROID_NDK_VERSION")
    if (!envNdkVersion.isNullOrBlank()) {
        ndkVersion = envNdkVersion
    }

    defaultConfig {
        applicationId = "com.awan.sektor"
        minSdk = 26
        targetSdk = 35
        versionCode = 33
        versionName = "0.9.23-release"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resourceConfigurations += listOf("en", "in", "id", "ms", "es", "pt-rBR", "ru", "zh-rCN", "hi", "vi", "tr")

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                cFlags += listOf("-O2", "-D_FILE_OFFSET_BITS=64")
            }
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("floss") {
            dimension = "distribution"
            buildConfigField("boolean", "IS_PLAY_DISTRIBUTION", "false")
            buildConfigField("boolean", "MONETIZATION_ENABLED", "false")
            buildConfigField("boolean", "AD_PREVIEW_PLACEHOLDERS", "false")
        }
        create("play") {
            dimension = "distribution"
            val testAppId = "ca-app-pub-3940256099942544~3347511713"
            val testBannerId = "ca-app-pub-3940256099942544/6300978111"
            val testRewardedId = "ca-app-pub-3940256099942544/5224354917"
            val admobAppId = System.getenv("SEKTOR_ADMOB_APP_ID")?.trim().takeUnless { it.isNullOrEmpty() } ?: testAppId
            val admobBannerTopId = System.getenv("SEKTOR_ADMOB_BANNER_TOP_ID")?.trim().takeUnless { it.isNullOrEmpty() } ?: testBannerId
            val admobBannerBottomId = System.getenv("SEKTOR_ADMOB_BANNER_BOTTOM_ID")?.trim().takeUnless { it.isNullOrEmpty() } ?: testBannerId
            val admobRewardedId = System.getenv("SEKTOR_ADMOB_REWARDED_ID")?.trim().takeUnless { it.isNullOrEmpty() } ?: testRewardedId
            manifestPlaceholders["admobAppId"] = admobAppId
            buildConfigField("boolean", "IS_PLAY_DISTRIBUTION", "true")
            buildConfigField("boolean", "MONETIZATION_ENABLED", "true")
            buildConfigField("boolean", "AD_PREVIEW_PLACEHOLDERS", "false")
            buildConfigField("String", "ADMOB_BANNER_TOP_ID", "\"$admobBannerTopId\"")
            buildConfigField("String", "ADMOB_BANNER_BOTTOM_ID", "\"$admobBannerBottomId\"")
            buildConfigField("String", "ADMOB_REWARDED_ID", "\"$admobRewardedId\"")
        }
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("SEKTOR_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank()) {
                storeFile = file(ksPath)
                storePassword = System.getenv("SEKTOR_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SEKTOR_KEY_ALIAS")
                keyPassword = System.getenv("SEKTOR_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val ksPath = System.getenv("SEKTOR_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += listOf("gzbin", "bin")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    testOptions {
        unitTests.all { test ->
            test.testLogging {
                events("started", "passed", "failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                showExceptions = true
                showCauses = true
                showStackTraces = true
                showStandardStreams = true
            }
            val hostNativeDir = System.getenv("RUFUS_HOST_NATIVE_DIR")
            if (!hostNativeDir.isNullOrBlank()) {
                test.systemProperty("java.library.path", hostNativeDir)
                test.environment("LD_LIBRARY_PATH", hostNativeDir)
                test.jvmArgs("-Xcheck:jni", "-XX:ErrorFile=${project.projectDir}/hs_err_pid%p.log")
            }
        }
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/*.version",
                "/META-INF/androidx.*.version",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json"
            )
        }
    }
}

dependencies {
    "playImplementation"("com.google.android.gms:play-services-ads:23.6.0")
    "playImplementation"("com.google.android.ump:user-messaging-platform:3.1.0")
    "playImplementation"("com.android.billingclient:billing-ktx:7.1.1")
    "playImplementation"("androidx.fragment:fragment:1.8.5")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
