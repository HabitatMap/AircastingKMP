package pl.llp.aircasting.di

import org.koin.dsl.module
import org.koin.mp.KoinPlatform
import platform.Foundation.NSBundle
import pl.llp.aircasting.AppEnvironment
import pl.llp.aircasting.data.network.upload.UploadBackstop
import pl.llp.aircasting.diagnostics.CrashReporter
import pl.llp.aircasting.diagnostics.logDirectory
import pl.llp.aircasting.diagnostics.startCrashReporting
import pl.llp.aircasting.diagnostics.startLogFile

fun startKoinIos() {
  // Set per build configuration in Config.xcconfig, and passed on by Info.plist.
  val environment = AppEnvironment.of(NSBundle.mainBundle.objectForInfoDictionaryKey("AppEnvironment") as? String)
  val logFile = startLogFile(logDirectory())
  val crashReporter = startCrashReporting(environment, logFile) // before Koin, whose startup jobs already log
  initKoin(environment) { modules(module { single<CrashReporter> { crashReporter } }) }
}

/** Called from Swift when the scene goes to background. */
fun scheduleUploadBackstop() = KoinPlatform.getKoin().get<UploadBackstop>().schedule()
