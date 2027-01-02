import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.ksp)
}

// Release signing lives in keystore.properties (kept out of version control).
// Without it the release build falls back to unsigned output.
val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("keystore.properties")
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}

android {
    namespace = "com.example.motolog"
    compileSdk = 35
    defaultConfig {
        applicationId = "io.github.pranav_p_s.motolog"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "2.1.0"
    }

    if (keystorePropertiesFile.exists()) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                enableV3Signing = true // allows key rotation later
            }
        }
    }

    buildTypes {
        release {
            // R8 shrinking is required to stay under the 8 MB APK budget;
            // material-icons-extended alone is far larger when unshrunk.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePropertiesFile.exists()) {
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
      aidl = false
      buildConfig = false
      shaders = false
    }

    packaging {
      resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
      }
    }
}

// Lists and lambdas count as unchanged while they are the same object, so untouched cards are skipped.
composeCompiler {
    enableStrongSkippingMode = true
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)

  // Room
  implementation(libs.room.runtime)
  implementation(libs.room.ktx)
  ksp(libs.room.compiler)

  // Location
  implementation(libs.play.services.location)
  implementation(libs.kotlinx.coroutines.play.services)

  // On-device text recognition. Uses the Play Services (unbundled) artifact so the
  // recognition model is delivered outside the APK and the size budget holds.
  implementation(libs.play.services.mlkit.text.recognition)

  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)

  // Biometric, Fragment & AppCompat
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.fragment)
  implementation(libs.androidx.appcompat)
  implementation(libs.google.material)

  // WorkManager
  implementation(libs.androidx.work)

  // Newer than what Compose brings: that one cannot apply src/main/baseline-prof.txt on Android 15 and later
  implementation(libs.androidx.profileinstaller)

  // Navigation
  implementation(libs.androidx.navigation.compose)

  // Unit tests
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.androidx.test.core)
  testImplementation(libs.json)
}
