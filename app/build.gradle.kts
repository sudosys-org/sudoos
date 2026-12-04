import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.sudosys.sudoos"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sudosys.sudoos"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            // proot binaries are shipped for these ABIs (see scripts/fetch-proot.sh)
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    // Two distribution channels from one codebase:
    //  full -> sideloaded APK: all-files storage access, battery-optimisation exemption
    //  play -> Google Play: only policy-friendly permissions
    flavorDimensions += "channel"
    productFlavors {
        create("full") {
            dimension = "channel"
            buildConfigField("boolean", "FULL_ACCESS", "true")
        }
        create("play") {
            dimension = "channel"
            buildConfigField("boolean", "FULL_ACCESS", "false")
        }
    }

    // Release signing: create keystore.properties (git-ignored) with
    // storeFile=/abs/path/release.jks, storePassword=..., keyAlias=..., keyPassword=...
    val keystoreProps = rootProject.file("keystore.properties")
    if (keystoreProps.exists()) {
        val props = Properties().apply { keystoreProps.inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = file(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    packaging {
        // Native libs must be extracted to disk so proot (an executable) can be exec()'d.
        jniLibs.useLegacyPackaging = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Terminal emulator + view (Apache-2.0), includes the PTY JNI (libtermux.so)
    implementation("com.github.termux.termux-app:terminal-view:v0.118.1")

    // tar extraction of the Ubuntu rootfs
    implementation("org.apache.commons:commons-compress:1.27.1")
}
