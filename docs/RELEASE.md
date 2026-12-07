# Release build

Target stores: Xiaomi GetApps (signed APK, primary), RuStore (APK), optionally an AAB.

## Build

Release signing reads four values from Gradle properties (`~/.gradle/gradle.properties`) or from environment
variables with the same names (for CI):

- `TRAININGLOOP_KEYSTORE_FILE` - absolute path to the keystore
- `TRAININGLOOP_KEYSTORE_PASSWORD`
- `TRAININGLOOP_KEY_ALIAS` - `trainingloop`
- `TRAININGLOOP_KEY_PASSWORD`

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:assembleRelease :app:bundleRelease :app:lintRelease
```

Outputs:

- `app/build/outputs/apk/release/app-release.apk` - signed APK
- `app/build/outputs/bundle/release/app-release.aab` - signed bundle

If `TRAININGLOOP_KEYSTORE_FILE` is not set, Gradle prints a warning and the release APK is named
`app-release-unsigned.apk`. Debug builds are not affected.

On the owner's machine the signing properties are set, so every local `assembleRelease` is signed with the real
key. For throwaway tests (for example an R8 check on the emulator) re-sign a copy outside the repository with a
test key; never pass the real APK around as a test build.

Verify the signature:

```sh
apksigner verify -v --print-certs app/build/outputs/apk/release/app-release.apk
```

Release builds use R8 (minify and resource shrinking). Keep rules are in `app/proguard-rules.pro`
(kotlinx.serialization, type-safe navigation routes). Dependency metadata blobs are
disabled (`dependenciesInfo`) because third-party stores do not need them.

## Signing key

- Keystore: `~/Keys/trainingloop/trainingloop-release.jks` (PKCS12, RSA 4096, alias `trainingloop`, valid 30 years),
  outside the repository.
- Credentials: `~/.gradle/gradle.properties` and the macOS Keychain (service `TrainingLoop Android keystore`,
  account `trainingloop-release`). Never commit them.

**Back up the keystore and its password in a safe place (offline copy plus a password manager). If the key is
lost, the app cannot be updated in the stores: users would have to install a new app under a new signature.**

Certificate SHA-256 (`CN=Aleksandr Vasilev, O=TrainingLoop`, RSA 4096; read with `apksigner verify --print-certs`
from a release APK built on 2026-12-06):

```
59:98:4D:33:27:77:20:CB:B0:D0:A8:A2:21:7D:E3:16:67:E2:C9:41:E2:21:AD:7F:95:59:43:4C:20:01:A1:80
```

TrainingLoop has its own key, not SetLoop's: the two apps are signed and updated independently.

APK signature schemes: v2 (minSdk 26 does not need v1). Stores that re-sign (for example Google Play App
Signing) are not used here.

## Version bump

1. Set `versionName` in `app/build.gradle.kts` (keep it equal to the iOS `MARKETING_VERSION`).
2. Increase `versionCode` by 1 on every upload to any store. It never decreases.
3. Build, verify the signature, run the smoke test on a release build (Workouts list and week strip, template
   editor save, workout: tick a set, rest in the notification with the screen off, +10 / Skip / Done from the
   notification, set timer; finish and summary, History record and edit, exercise chart and records, Calendar
   session started and shown as done, Settings, process restart with a workout running), then upload.

Current: `versionName` 1.3.2, `versionCode` 3 (first Android release: 1.3, `versionCode` 1, following iOS 1.3).

## Permissions

From `app/src/main/AndroidManifest.xml`:

- `FOREGROUND_SERVICE` - `WorkoutService` runs for the whole workout so the rest and the set timer, their
  notification and their signals survive the screen being off.
- `FOREGROUND_SERVICE_SPECIAL_USE` - required service type on Android 14+; no standard type fits a workout log's
  countdowns. Subtype in the `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` property: "Workout log: rest and set timer
  countdowns with sound signals".
- `POST_NOTIFICATIONS` (runtime, Android 13+) - the ongoing workout notification: rest countdown with +10 and
  Skip, the current set with Done or Start, the set timer with Stop; and "Rest is over" / "Time is up" when the
  app can't play the end signal itself (sounds and voice off, or Silent Mode followed). Asked once when a workout
  starts; the workout runs without it.
- `WAKE_LOCK` - a partial wake lock held only while a rest or set-timer countdown with signals is running (plus a
  short margin), so the end signal comes on time with the screen off.
- `VIBRATE` - vibration with the end-of-rest and set-timer signals (Settings, Vibration).

The manifest also declares a `<queries>` entry for `android.intent.action.TTS_SERVICE` (package visibility for
the voice prompts on Android 11+); it is not a permission. There is no network, storage, phone or location
permission: calls are detected from the audio mode, without `READ_PHONE_STATE`.

## Backup

`allowBackup` is on, so the Room database (`trainingloop.db`: templates, exercises, workouts, calendar
sessions) and the `settings` and `tips` DataStores go to Android cloud backup and device transfer. There is no
iCloud-style sync. `res/xml/data_extraction_rules.xml` (Android 12+, both `cloud-backup` and `device-transfer`) and
`res/xml/backup_rules.xml` (Android 11 and older) exclude two SharedPreferences files:

- `workout_snapshot.xml` - the workout in progress (iOS keeps it on the device too);
- `start_flow.xml` - whether the notification permission was already asked on this device.
