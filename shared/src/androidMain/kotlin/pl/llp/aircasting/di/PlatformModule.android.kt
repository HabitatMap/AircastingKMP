package pl.llp.aircasting.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import android.bluetooth.BluetoothManager
import android.content.Context
import com.russhwolf.settings.Settings
import com.russhwolf.settings.SharedPreferencesSettings
import pl.llp.aircasting.bluetooth.AirBeamConnector
import pl.llp.aircasting.bluetooth.transport.CompositeAirBeamConnector
import pl.llp.aircasting.bluetooth.transport.ble.BleAirBeamConnector
import pl.llp.aircasting.bluetooth.transport.classic.ClassicAirBeamConnector
import pl.llp.aircasting.home.AndroidLocationProvider
import pl.llp.aircasting.home.LocationProvider
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import org.koin.dsl.binds
import org.koin.dsl.module
import pl.llp.aircasting.AppVersion
import pl.llp.aircasting.battery.AndroidBatteryNotifier
import pl.llp.aircasting.battery.BatteryNotifier
import pl.llp.aircasting.bluetooth.AndroidBluetoothRadio
import pl.llp.aircasting.bluetooth.BluetoothRadio
import pl.llp.aircasting.data.local.AndroidDatabaseDriverFactory
import pl.llp.aircasting.data.local.DatabaseDriverFactory
import pl.llp.aircasting.data.network.upload.UploadBackstop
import pl.llp.aircasting.data.network.upload.WorkManagerUploadBackstop
import pl.llp.aircasting.explore.AndroidPlaceSearch
import pl.llp.aircasting.explore.PlaceSearch
import pl.llp.aircasting.recording.KeepAwake
import pl.llp.aircasting.recording.GpsMonitor
import pl.llp.aircasting.recording.PhoneLocation
import pl.llp.aircasting.recording.TrackedPhoneLocation
import pl.llp.aircasting.recording.WakeLockKeepAwake
import pl.llp.aircasting.recording.androidLocationFixes
import pl.llp.aircasting.settings.mic.AndroidMicrophoneLevelSource
import pl.llp.aircasting.settings.mic.MicrophoneLevelSource

actual fun platformModule() = module {
  single<PlaceSearch> { AndroidPlaceSearch(get()) }
  single<MicrophoneLevelSource> { AndroidMicrophoneLevelSource(get()) }
  single<AirBeamConnector> {
    CompositeAirBeamConnector(listOf(get<BleAirBeamConnector>(), get<ClassicAirBeamConnector>()))
  }
  single<Settings> {
    SharedPreferencesSettings(
      get<Context>().getSharedPreferences("aircasting_settings", Context.MODE_PRIVATE),
    )
  }
  single { TrackedPhoneLocation(androidLocationFixes(get()), CoroutineScope(SupervisorJob() + Dispatchers.Default), get()) }
    .binds(arrayOf(PhoneLocation::class, GpsMonitor::class))
  single { ClassicAirBeamConnector(get(), get<BluetoothManager>().adapter) }
  single { get<Context>().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager }
  single<BluetoothRadio> { AndroidBluetoothRadio(get(), get<BluetoothManager>().adapter) }
  single<LocationProvider> { AndroidLocationProvider(get()) }
  single<DatabaseDriverFactory> { AndroidDatabaseDriverFactory(get()) }
  single<UploadBackstop> { WorkManagerUploadBackstop(get()) }
  single<BatteryNotifier> { AndroidBatteryNotifier(get()) }
  single<KeepAwake> { WakeLockKeepAwake(get()) }
  single {
    val ctx = get<Context>()
    @Suppress("DEPRECATION") // PackageInfoFlags overload needs API 33; minSdk here is 28
    AppVersion(
      ctx.packageManager.getPackageInfo(
        ctx.packageName,
        0
      ).versionName.orEmpty()
    )
  }
}

actual fun platformHttpEngine(): HttpClientEngine {
  return OkHttp.create()
}