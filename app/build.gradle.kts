import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.ggstream"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ggstream"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        // OAuth client secret lives only in local.properties
        // (gitignored) on the build machine, never in source.
        // Google flagged the previously committed secret as
        // publicly exposed; it must be rotated in Cloud Console
        // and the new value placed in local.properties as
        // youtubeClientSecret=<value>
        val localProps = Properties()
        val localFile = rootProject.file("local.properties")
        if (localFile.exists()) {
            localFile.inputStream().use { localProps.load(it) }
        }
        buildConfigField(
            "String",
            "YOUTUBE_CLIENT_SECRET",
            "\"" + (localProps.getProperty("youtubeClientSecret") ?: "") + "\""
        )
        // Universal APK: package both 32-bit (armeabi-v7a) and 64-bit
        // (arm64-v8a) native libs, so one APK installs on either. The
        // APK is bigger, but Android loads only the libs matching the
        // device's ABI. Only these two ABIs — no x86/mips, which the
        // Rust core is not built for (a device on those ABIs would
        // crash loading the Rust library if they were included).
        ndk {
            abiFilters.add("armeabi-v7a")
            abiFilters.add("arm64-v8a")
        }
    }

    signingConfigs {
        getByName("debug") {
            val ks = rootProject.file("debug.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword =
                    providers.gradleProperty("debugStorePassword").orElse("android").get()
                keyAlias =
                    providers.gradleProperty("debugKeyAlias").orElse("androiddebugkey").get()
                keyPassword =
                    providers.gradleProperty("debugKeyPassword").orElse("android").get()
            }
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
            // R8 + resource shrinking on debug too: this is the build the
            // user installs and tests, so the memory saving has to apply
            // here, not only to release. It makes debug builds slower.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        release {
            // Signed with the debug keystore ONLY so this release build can
            // install over the debug build for local performance testing
            // (same signature, keeps the YouTube sign-in and settings).
            // This must NEVER be distributed: the debug key is public.
            // A real release needs its own keystore and signingConfig.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.browser:browser:1.8.0")
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.security:security-crypto:1.0.0")
    testImplementation("junit:junit:4.13.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
