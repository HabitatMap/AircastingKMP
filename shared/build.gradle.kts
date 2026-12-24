import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.kotlinMultiplatform)
  alias(libs.plugins.androidMultiplatformLibrary)
  alias(libs.plugins.composeMultiplatform)
  alias(libs.plugins.composeCompiler)
  alias(libs.plugins.kotlinSerialization)
  alias(libs.plugins.sqldelight)
}

kotlin {
  listOf(
    iosArm64(),
    iosSimulatorArm64()
  ).forEach { iosTarget ->
    iosTarget.binaries.framework {
      baseName = "Shared"
      isStatic = true
    }
  }

  swiftPMDependencies {
    iosMinimumDeploymentTarget.set("16.0")
    swiftPackage(
      url = url("https://github.com/googlemaps/ios-maps-sdk.git"),
      version = exact("11.2.0"),
      products = listOf(product("GoogleMaps")),
    )
    swiftPackage(
      url = url("https://github.com/googlemaps/ios-places-sdk.git"),
      version = exact("11.2.0"),
      products = listOf(product("GooglePlaces")),
    )
    // Must be the version the Sentry KMP SDK (libs.sentry.kmp) was built against: see its release notes.
    swiftPackage(
      url = url("https://github.com/getsentry/sentry-cocoa.git"),
      version = exact("9.35.0"),
      products = listOf(product("Sentry")),
    )
  }

  android {
    namespace = "pl.llp.aircasting.shared"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    minSdk = libs.versions.android.minSdk.get().toInt()

    compilerOptions {
      jvmTarget = JvmTarget.JVM_17
    }
    androidResources {
      enable = true
    }
    withHostTest {
      isIncludeAndroidResources = true
    }
  }

  sourceSets {
    // Virtual time (advanceUntilIdle, runCurrent, ...) is still marked experimental. Tests only.
    matching { it.name.endsWith("Test") }.configureEach {
      languageSettings.optIn("kotlinx.coroutines.ExperimentalCoroutinesApi")
    }
    iosMain.dependencies {
      implementation(libs.ktor.client.darwin)
      implementation(libs.sqldelight.native.driver)
    }
    androidMain.dependencies {
      implementation(libs.places)
      implementation(libs.compose.uiToolingPreview)
      implementation(libs.androidx.core.ktx)
      implementation(libs.androidx.activity.compose)
      implementation(libs.ktor.client.okhttp)
      implementation(libs.play.services.location)
      implementation(libs.sqldelight.android.driver)
      implementation(libs.androidx.work.runtime)
      implementation(libs.maps.compose)
    }
    commonMain.dependencies {
      implementation(libs.sentry.kmp)
      implementation(libs.kotlinx.io.core)
      implementation(libs.ktor.client.core)
      implementation(libs.ktor.client.content.negotiation)
      implementation(libs.ktor.serialization.kotlinx.json)
      implementation(libs.kotlinx.serialization.json)
      implementation(libs.kotlinx.datetime)
      implementation(libs.vico.compose)
      implementation(libs.compose.runtime)
      implementation(libs.compose.foundation)
      implementation(libs.compose.material3)
      implementation(libs.compose.ui)
      // Common `BackHandler`: Android's system back on one side, iOS' back-swipe gesture on the
      // other. Ships as its own artifact, so `compose.ui` alone does not bring it in.
      implementation(libs.compose.ui.backhandler)
      implementation(libs.compose.components.resources)
      implementation(libs.compose.uiToolingPreview)
      implementation(libs.androidx.lifecycle.viewmodelCompose)
      implementation(libs.androidx.lifecycle.runtimeCompose)
      implementation(libs.androidx.navigation.compose)
      implementation(libs.kable.core)
      implementation(libs.kotlinx.coroutines.core)
      implementation(libs.koin.core)
      implementation(libs.koin.compose)
      implementation(libs.koin.compose.viewmodel)
      implementation(libs.kermit)
      implementation(libs.lyricist)
      implementation(libs.multiplatform.settings)
      implementation(libs.sqldelight.coroutines.extensions)
      implementation(libs.sqldelight.primitive.adapters)
    }
    commonTest.dependencies {
      implementation(libs.ktor.client.mock)
      implementation(libs.kotlin.test)
      implementation(libs.kotlinx.coroutines.test)
      implementation(libs.turbine)
      implementation(libs.multiplatform.settings.test)
    }
    getByName("androidHostTest").dependencies {
      implementation(libs.sqldelight.sqlite.driver)
    }
  }
}

dependencies {
  androidRuntimeClasspath(libs.compose.uiTooling)
}

sqldelight {
  databases {
    create("AppDatabase") {
      packageName.set("pl.llp.aircasting.data.local.db")
    }
  }
}