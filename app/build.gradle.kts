plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val releaseKeystore: String? = System.getenv("UMBRA_KEYSTORE_FILE")

android {
    namespace = "com.parkpilot.umbra"
    // Compose 1.13 needs the 37.1 API level.
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.parkpilot.umbra"
        // Shield TV Pro (2019) runs Android 11. API 30 also brings Surface.setFrameRate.
        minSdk = 30
        targetSdk = 36
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("UMBRA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("UMBRA_KEY_ALIAS")
                keyPassword = System.getenv("UMBRA_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Non-debuggable, so Compose runs at full speed. R8 stays off until keep rules for
            // smbj (reflective event bus) and BouncyCastle have been written and tested.
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
        }
    }
    // Instrumented tests run against the same build type that gets published.
    testBuildType = "release"

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/versions/**/OSGI-INF/**",
            "META-INF/{DEPENDENCIES,LICENSE*,NOTICE*,AL2.0,LGPL2.1}",
        )
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.testLogging { showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; events("passed", "skipped", "failed") } }
    }
}

kotlin {
    compilerOptions {
        optIn.add("androidx.media3.common.util.UnstableApi")
    }
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation) // LazyColumn/LazyVerticalGrid: tv-foundation's own were removed
    implementation(libs.tv.material)
    implementation(libs.tv.foundation)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.datasource)
    implementation(libs.media3.ui)

    implementation(libs.smbj)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    // Used from phase 2 on.
    implementation(libs.coil.compose)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}
