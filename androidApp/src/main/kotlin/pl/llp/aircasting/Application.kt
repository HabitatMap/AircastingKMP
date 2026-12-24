package pl.llp.aircasting

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import java.io.File
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import pl.llp.aircasting.data.network.upload.UploadBackstop
import pl.llp.aircasting.di.MicrophoneHost
import pl.llp.aircasting.di.initKoin
import pl.llp.aircasting.diagnostics.CrashReporter
import pl.llp.aircasting.diagnostics.SentrySettings
import pl.llp.aircasting.diagnostics.startCrashReporting
import pl.llp.aircasting.diagnostics.startLogFile
import pl.llp.aircasting.recording.BackgroundSessionHost
import pl.llp.aircasting.service.ForegroundServiceSessionHost
import pl.llp.aircasting.service.MicrophoneServiceHost

class AircastingApp : Application() {
  override fun onCreate() {
    super.onCreate()
    val environment = AppEnvironment.of(BuildConfig.BUILD_TYPE)
    // Not backed up and never cleared by the system, unlike cacheDir.
    val logFile = startLogFile(File(noBackupFilesDir, "logs").path)
    // Before Koin, whose startup jobs already log
    val crashReporter = startCrashReporting(
      SentrySettings(
        environment = environment,
        release = "${BuildConfig.APPLICATION_ID}@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}",
        logFile = logFile,
      ),
    )
    initKoin(environment) {
      androidContext(this@AircastingApp)
      modules(module {
        single<CrashReporter> { crashReporter }
        single<BackgroundSessionHost> { ForegroundServiceSessionHost(get()) }
        single<BackgroundSessionHost>(MicrophoneHost) { MicrophoneServiceHost(get()) }
      })
    }
    // Last activity stopped: the process may be killed soon, so hand pending uploads to WorkManager.
    ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
      override fun onStop(owner: LifecycleOwner) = get<UploadBackstop>().schedule()
    })
  }
}
