# Android development setup

Use JDK 17 and the checked-in Gradle wrapper. Install Android SDK Platform 36, Build Tools 35.0.0 and Platform-Tools through Android Studio or the SDK manager.

```sh
sdkmanager 'platforms;android-36' 'build-tools;35.0.0' platform-tools
./gradlew ktlintCheck lintDebug testDebugUnitTest assembleDebug
```

Open the repository root in Android Studio. Set its Gradle JDK to 17 and select the installed Android SDK. Command-line builds use `ANDROID_HOME` or the machine-local `sdk.dir` in `local.properties`.

The scaffold produces separate debug APKs for the manager and the synthetic source.

| Module | Application ID | Debug APK |
| --- | --- | --- |
| `:app` | `com.distractionmanager.manager` | `app/build/outputs/apk/debug/app-debug.apk` |
| `:spike-source` | `com.distractionmanager.spikesource` | `spike-source/build/outputs/apk/debug/spike-source-debug.apk` |

## Run the synthetic source

```sh
adb devices -l
adb -s SERIAL install -r spike-source/build/outputs/apk/debug/spike-source-debug.apk
adb -s SERIAL shell am start -n com.distractionmanager.spikesource/.SyntheticSourceActivity
```

Replace `SERIAL` with the target device's ADB serial. On Android 13 or later, tap **Post now**, grant notifications, then tap **Post now** again. Verify the alert in the shade. Use **Open channel settings** to verify sound and vibration are enabled. Heads-up behavior depends on the device and system settings.

Tap **Post in 10 seconds** and lock the screen for a locked trial. The delay runs while the source activity instance is alive. Keep the source process running until it fires. Tap **Post now** twice without clearing to exercise an update on the same notification key, or use **Clear test notification** between baseline trials. Record the visible trial ID and observe sound, vibration, shade, and heads-up or lock-screen presentation independently.

The source activity, source posting permission, and manager listener are debug-only.

## Run the manager spike

Use a dedicated test device or emulator with synthetic notifications only. Install the manager alongside the source.

```sh
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL shell am start -n com.distractionmanager.manager/.SpikeActivity
adb -s SERIAL logcat -s CaptureSpike:I
```

Open notification access settings from the manager and enable Distraction Manager. Wait for `listener_connected` in Logcat. Select a mode in the manager, then post a fresh trial in the source.

| Mode | Expected shade and inbox state |
| --- | --- |
| Instant | The original stays visible. Refresh saved trials and check the current ID is absent. |
| Hold | Log order is callback → commit → cancellation request. Check for a removal callback and confirm the shade is clear. Refresh saved trials and verify the ID remains after restarting the manager. |
| Inject evaluation failure | The original stays visible. No commit or cancellation request for the ID. |
| Inject save rollback | The original stays visible. No committed row or cancellation request for the ID. |

Use a new trial ID for each run. A removal callback records Android's reason and does not by itself identify which listener made the request. Record sound, vibration, heads-up and shade outcomes separately using the physical-device matrix in the [build plan](V1%20Build%20Plan.md).
