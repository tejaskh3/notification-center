plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.distractionmanager.manager"
    ndkVersion = libs.versions.ndk.get()
    compileSdk =
        libs.versions.compile.sdk
            .get()
            .toInt()

    defaultConfig {
        applicationId = "com.distractionmanager.manager"
        minSdk =
            libs.versions.min.sdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.target.sdk
                .get()
                .toInt()
        versionCode =
            providers
                .gradleProperty("distributionVersionCode")
                .orElse("1")
                .map { value ->
                    requireNotNull(value.toIntOrNull()?.takeIf { it in 1..2_100_000_000 }) {
                        "distributionVersionCode must be an integer from 1 to 2100000000."
                    }
                }.get()
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Distribution builds supply the public download page.
        resValue("string", "weekly_share_download_url", providers.gradleProperty("weeklyShareDownloadUrl").orElse("").get())
        resValue("string", "privacy_policy_url", providers.gradleProperty("privacyPolicyUrl").orElse("").get())
    }

    sourceSets.named("androidTest") { assets.srcDir("schemas") }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

ksp {
    arg("room.schemaLocation", file("schemas").path)
}

dependencies {
    // Keep Compose and the Room migration-test runtime on the same serialization version.
    implementation(platform(libs.kotlinx.serialization.bom))
    implementation(libs.room.runtime)
    implementation(libs.sqlite.bundled)
    ksp(libs.room.compiler)
    implementation(project(":domain"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.compose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.work.runtime)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    // The older transitive Espresso uses an InputManager method removed on Android 17.
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.junit)
    testImplementation(libs.junit)
}
