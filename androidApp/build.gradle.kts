import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
  alias(libs.plugins.androidApplication)
  alias(libs.plugins.composeMultiplatform)
  alias(libs.plugins.composeCompiler)
}

kotlin {
  compilerOptions {
    jvmTarget = JvmTarget.JVM_17
  }
}
dependencies {
  implementation(projects.shared)
  implementation(libs.koin.android)
  implementation(libs.androidx.activity.compose)
  implementation(libs.compose.uiToolingPreview)
  implementation(libs.androidx.core.splashscreen)
  implementation(libs.androidx.lifecycle.process)

  debugImplementation(libs.compose.uiTooling)
}

android {
  namespace = "pl.llp.aircasting"
  compileSdk = libs.versions.android.compileSdk.get()
    .toInt()

  defaultConfig {
    applicationId = "pl.llp.aircasting"
    minSdk = libs.versions.android.minSdk.get()
      .toInt()
    targetSdk = libs.versions.android.targetSdk.get()
      .toInt()
    versionCode = 312
    versionName = "5.4.1-exp"
    val localProperties = Properties().apply {
      rootProject.file("local.properties")
        .takeIf { it.exists() }
        ?.inputStream()
        ?.use { load(it) }
    }
    manifestPlaceholders["MAPS_API_KEY"] = localProperties.getProperty("MAPS_API_KEY", "")
    manifestPlaceholders["PLACES_API_KEY"] = localProperties.getProperty("PLACES_API_KEY", "")
  }
  buildFeatures {
    buildConfig = true
  }
  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
  buildTypes {
    getByName("release") {
      isMinifyEnabled = false
    }
    // Release on the experimental server, tested before each release (AppEnvironment).
    create("qa") {
      initWith(getByName("release"))
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}