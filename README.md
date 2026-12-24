This is a Kotlin Multiplatform project targeting Android, iOS.

* [/iosApp](./iosApp/iosApp) contains an iOS application. Even if you’re sharing your UI with Compose Multiplatform,
  you need this entry point for your iOS app. This is also where you should add SwiftUI code for your project.

* [/shared](./shared/src) is for code that will be shared across your Compose Multiplatform applications.
  It contains several subfolders:
  - [commonMain](./shared/src/commonMain/kotlin) is for code that’s common for all targets.
  - Other folders are for Kotlin code that will be compiled for only the platform indicated in the folder name.
    For example, if you want to use Apple’s CoreCrypto for the iOS part of your Kotlin app,
    the [iosMain](./shared/src/iosMain/kotlin) folder would be the right place for such calls.
    Similarly, if you want to edit the Desktop (JVM) specific part, the [jvmMain](./shared/src/jvmMain/kotlin)
    folder is the appropriate location.

### Running the apps

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use these commands and options:

- Android app: `./gradlew :androidApp:assembleDebug`
- iOS app: open the [/iosApp](./iosApp) directory in Xcode and run it from there.

### Environments

| Build | Server | Sentry environment | Android | iOS |
|---|---|---|---|---|
| Debug | experimental.aircasting.org | `debug` | `assembleDebug` | scheme `iosApp`, Run |
| QA | experimental.aircasting.org | `qa` | `assembleQa` | scheme `iosApp QA`, Run or Archive |
| Release | aircasting.org | `release` | `assembleRelease` | scheme `iosApp`, Archive |

QA is the release build on the experimental server, tested before each release. The servers are in
[`AppEnvironment`](./shared/src/commonMain/kotlin/pl/llp/aircasting/AppEnvironment.kt).

All three share one application id, so one replaces another on a phone, and an update keeps its data and
sign-in. Uninstall the app before switching between servers.

### Google Maps / Places keys (Android)

Put `MAPS_API_KEY` and `PLACES_API_KEY` in `local.properties`. Both keys only accept requests from the
Android apps they list, so a debug build gets a blank map and no place suggestions until the key
lists package `pl.llp.aircasting` together with **your** debug certificate's SHA-1:

```bash
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android | grep SHA1
```

Add it under *Google Cloud Console → APIs & Services → Credentials → (key) → Android apps*. Each
developer's debug keystore has a different SHA-1, so each one needs adding. iOS keys are restricted by
bundle id instead, so signing doesn't affect them.

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Android tests: `./gradlew :shared:testAndroidHostTest`
- iOS tests: `./gradlew :shared:iosSimulatorArm64Test`

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…