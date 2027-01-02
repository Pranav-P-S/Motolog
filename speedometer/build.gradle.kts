import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// The release key, kept out of git. Losing it means users can never update, so back it up.
val keystore = Properties().apply {
    file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "com.example.speedometer"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.github.pranav_p_s.speedometer" // permanent: changing it breaks updates
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.3.0"
    }
    if (!keystore.isEmpty) signingConfigs.create("release") {
        storeFile = file(keystore.getProperty("storeFile"))
        storePassword = keystore.getProperty("storePassword")
        keyAlias = keystore.getProperty("keyAlias")
        keyPassword = keystore.getProperty("keyPassword")
        enableV3Signing = true // allows the key to be replaced some day
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Without a release key, sign with this machine's debug key so the APK still installs.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        // Nothing outside this module calls in, so runtime null checks on parameters are dead weight.
        freeCompilerArgs += listOf("-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions")
    }
    packaging.resources.excludes += listOf("/kotlin/**", "/META-INF/**", "DebugProbesKt.bin")
}

// Deliberately no runtime dependencies: everything used is in the Android framework.
dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.json) // stands in for Android's own
}
