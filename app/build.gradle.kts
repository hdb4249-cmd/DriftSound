import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.brgvlabs.driftsound"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.brgvlabs.driftsound"
    minSdk = 26
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    fun escapeBuildConfigString(raw: String): String =
      raw.replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "")
        .replace("\r", "")

    fun readConfigValue(name: String): String =
      (providers.gradleProperty(name).orNull
        ?: providers.environmentVariable(name).orNull
        ?: "").trim()

    release {
      val releaseAdmobAppId = readConfigValue("ADMOB_APP_ID")
      val releaseBannerId = readConfigValue("ADMOB_BANNER_ID")
      val releaseRewardedId = readConfigValue("ADMOB_REWARDED_ID")
      val releasePrivacyUrl = readConfigValue("PRIVACY_POLICY_URL")

      val missingReleaseKeys = listOf(
        "ADMOB_APP_ID" to releaseAdmobAppId,
        "ADMOB_BANNER_ID" to releaseBannerId,
        "ADMOB_REWARDED_ID" to releaseRewardedId,
        "PRIVACY_POLICY_URL" to releasePrivacyUrl
      ).filter { it.second.isBlank() }.map { it.first }

      val isReleaseBuildRequested = gradle.startParameter.taskNames.any { task ->
        task.contains("release", ignoreCase = true) ||
          task.equals("build", ignoreCase = true) ||
          task.endsWith(":build", ignoreCase = true) ||
          task.equals("assemble", ignoreCase = true) ||
          task.endsWith(":assemble", ignoreCase = true)
      }
      if (isReleaseBuildRequested && missingReleaseKeys.isNotEmpty()) {
        logger.warn(
          "Release build is missing Gradle/env config values: ${missingReleaseKeys.joinToString(", ")}. " +
            "Ads and/or Privacy Policy links will be disabled in this build."
        )
      }

      val sanitizedAppIdPlaceholder = releaseAdmobAppId
        .replace("\"", "")
        .replace("\n", "")
        .replace("\r", "")
      manifestPlaceholders["admobAppId"] = sanitizedAppIdPlaceholder
      buildConfigField("String", "ADMOB_APP_ID", "\"${escapeBuildConfigString(releaseAdmobAppId)}\"")
      buildConfigField("String", "ADMOB_BANNER_ID", "\"${escapeBuildConfigString(releaseBannerId)}\"")
      buildConfigField("String", "ADMOB_REWARDED_ID", "\"${escapeBuildConfigString(releaseRewardedId)}\"")
      buildConfigField("String", "PRIVACY_POLICY_URL", "\"${escapeBuildConfigString(releasePrivacyUrl)}\"")

      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      val debugPrivacyUrl = readConfigValue("PRIVACY_POLICY_URL")

      manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
      buildConfigField("String", "ADMOB_APP_ID", "\"ca-app-pub-3940256099942544~3347511713\"")
      buildConfigField("String", "ADMOB_BANNER_ID", "\"ca-app-pub-3940256099942544/6300978111\"")
      buildConfigField("String", "ADMOB_REWARDED_ID", "\"ca-app-pub-3940256099942544/5224354917\"")
      buildConfigField("String", "PRIVACY_POLICY_URL", "\"${escapeBuildConfigString(debugPrivacyUrl)}\"")

      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.session)
  implementation(libs.play.services.ads)
  implementation(libs.user.messaging.platform)
  implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Firebase Auth with Google Sign-In requires all of the following to be uncommented together.
  // If you are using Firebase Auth with other providers (e.g. Email/Password), you may only need
  // firebase-auth.
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
