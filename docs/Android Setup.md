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

These are buildable shells. The feasibility slice will add the launcher activities, synthetic notification channel, listener, persistence and fault controls. The test task is wired for that code. Device tests begin when the spike is runnable.
