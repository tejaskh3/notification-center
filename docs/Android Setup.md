# Android development setup

Use JDK 17 and the checked-in Gradle wrapper. Install Android SDK Platform 36, Build Tools 35.0.0, Platform-Tools, and NDK 27.0.12077973 through Android Studio or the SDK manager. The release build uses the NDK to strip the bundled native libraries consistently.

```sh
sdkmanager 'platforms;android-36' 'build-tools;35.0.0' 'ndk;27.0.12077973' platform-tools
./gradlew ktlintCheck lintDebug :domain:test testDebugUnitTest assembleDebug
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

The synthetic source and the manager's feasibility spike listener are debug-only.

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

Use a new trial ID for each run. A removal callback records Android's reason. The debug log adds a correlation marker only if the same key and trial match a recent request in the current listener connection. Android does not identify the caller, so the marker does not prove attribution. Record sound, vibration, heads-up and shade outcomes separately using the physical-device matrix in the [build plan](V1%20Build%20Plan.md).

## Emulator smoke results

To repeat the smoke test, build both debug APKs, then boot a dedicated Android 16 (API 36) emulator in English. The script installs the APKs, changes notification permissions, and force-stops the manager on that emulator.

```sh
./gradlew :app:assembleDebug :spike-source:assembleDebug
adb devices -l
python3 scripts/spike_emulator_smoke.py emulator-5554
```

Replace `emulator-5554` with the listed emulator serial. The script checks Instant, Hold, both failure modes, listener permission revocation and recovery, and a same-key replacement before the debug cancellation generation check. It uses the active Android user. Use a disposable emulator user to isolate the saved synthetic trials and permission changes.

On 13 November 2026, the full smoke script passed again at revision `6c9cab4` on the Android 16 ARM64 16 KB emulator. The disposable user covered Instant, Hold, evaluation failure, save rollback, access revocation and recovery, replacement before the debug generation check, and sanitized chat metadata comparison. The user was removed after the trial.

On 11 November 2026, the debug APKs from commit `7d92d36` passed the following smoke cases on an ARM64 Android 16 (API 36) emulator. Both apps were exercised through their launcher activities. The shade checks used Android's active notification list, and the saved-state checks used the manager's refresh action.

| Mode | Observed result |
| --- | --- |
| Instant | Listener callback observed. The alert stayed active, with no saved row or cancellation request. |
| Hold | Callback → commit → cancellation request → removal callback. The alert left the active list. The saved trial was still visible after a force-stop and relaunch. |
| Inject evaluation failure | Alert stayed active, with no saved row, commit marker, or cancellation request. |
| Inject save rollback | Alert stayed active, with no saved row, commit marker, or cancellation request. |

The scripted rerun also passed access revocation and recovery. An alert posted with access revoked stayed active and out of the inbox. After access was restored, a fresh Hold trial was saved and removed.

This run used a headless emulator with audio disabled. Sound, vibration, heads-up and lock-screen presentation, OEM recovery, and physical-device race cases remain pending on the Pixel and budget handset. Use the [build plan's feasibility matrix](V1%20Build%20Plan.md) for that gate.

A fresh API 36 16 KB emulator user reran the smoke from `78e3de1` with the added same-key case. The replacement used the original Android key. The first trial logged a stale cancellation skip, the replacement committed before its cancellation request, and both copies remained saved. This trial covers replacement before the generation check.

## Samsung physical-device results

On 11 November 2026, the debug APKs from commit `3eca931` passed the unlocked capture checks on a Samsung SM-M075F running Android 16 (API 36). Verification used Android's active notification list, filtered spike logs, and the manager inbox.

| Case | Observed result |
| --- | --- |
| Instant | The original stayed active. No row was saved and no cancellation was requested. |
| Hold | The commit preceded the cancellation request and Android reported removal. The original left the active list and the saved row survived a manager force-stop and relaunch. |
| Injected evaluation failure and save rollback | Both originals stayed active. Neither trial produced a committed row or cancellation request. |
| Listener access revoked and restored | An alert posted during revocation stayed active and out of the inbox. A fresh Hold trial was saved and removed after regrant. |

The run did not verify audible sound, vibration, heads-up or lock-screen presentation. The Pixel run and the remaining reboot, update-race and OEM power checks are pending. These results support shade removal on the tested Samsung in the recorded cases.

### Samsung follow-up

The same Samsung passed three additional checks on 11 November 2026.

| Case | Observed result |
| --- | --- |
| Same-key update in Instant | Two distinct trial callbacks reached the listener while Android kept one unchanged active notification key. Both were left to Android. |
| Screen-off Instant | The delayed synthetic post reached the listener while the device was dozing. The original stayed active. |
| Screen-off Hold | The delayed post reached the listener while dozing. Commit preceded the cancellation request, Android reported removal, and the source key was absent from the active list. |

The screen-off trials verify processing and active-notification state. Sound, vibration, heads-up, lock-screen rendering, the Pixel run, and the remaining reboot, cancellation-race and OEM restriction cases are still open. The debug listener's access was revoked after the run.

### Controlled same-key cancellation race

On the same Samsung, select **Hold with delayed cancellation** in the manager and post from the source. After the first commit marker and within eight seconds, post again without clearing. The delay exists only in the debug manager.

The first request was skipped as stale. The replacement was committed before its own cancellation request and left the active list. Both saved rows remained in the inbox. This exercised replacement before the final generation check. A replacement between that check and Android's key-based cancellation remains a separate race.

## Safety adapter instrumentation

With a device or emulator connected, run the synthetic fixtures through Android's real notification classes.

```sh
./gradlew :app:connectedDebugAndroidTest
```

The tests construct notifications in memory. They require no listener grant and post no notifications. They exercise older current and historic messages, unreadable SMS-shaped content, malformed or missing message metadata, group summaries, calls, alarms, ongoing navigation, and routine text. The Samsung run also verified the Android default SMS role against the role reported by the device, using synthetic unreadable content. The Samsung required a targeted Google Messages visibility entry in addition to the standard SMS intent query. Other app classifiers and the minimum supported Android version still need their own fixtures and device checks.

## Digest recovery after process death

On a dedicated emulator, install the current debug app and instrumentation APKs. Then run the recovery checks for both sides of the posting boundary.

```bash
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
bash scripts/verify_digest_process_recovery.sh emulator-5554
```

Replace `emulator-5554` with the listed serial. Pass the ADB server port as the second script argument when it differs from 5037. To use a disposable emulator user, switch to it, unlock the emulator, and install both APKs for that user. Pass its numeric ID as the third argument. The script runs instrumentation and checks notification permission for that user. Each scenario kills the process after a durable claim. The first kills it before posting. The second posts through Android and then kills the process. The restarted app verifies that the posted summary survived, removes it through NotificationManager, and checks that neither the original slot nor the next slot posts. Both scenarios verify that the item remains active and unread. The script temporarily grants notification permission on API 33 and above when needed. The recovery run deletes its fixture database.

## WorkManager digest claim retry

Use a fresh synthetic emulator with the current debug app and instrumentation APKs installed. The fixture performs manual setup and writes a synthetic Inbox item to the app database. On API 33 and above, grant the debug app notification permission for this check.

```bash
adb -s emulator-5554 shell pm grant com.distractionmanager.manager android.permission.POST_NOTIFICATIONS
adb -s emulator-5554 shell am instrument -w -r \
  -e class com.distractionmanager.manager.digest.DigestWorkerRetryTest \
  -e runDigestWorkerRetry true \
  com.distractionmanager.manager.test/androidx.test.runner.AndroidJUnitRunner
```

Skip the permission command on older Android versions. The test aborts the first SQLite claim, removes the injected failure after WorkManager schedules a retry, and waits for the automatic retry to post one summary. It verifies that the Inbox item stays unread throughout.

## WorkManager pause-end scheduling

Use a fresh, unlocked emulator user with the current debug app and instrumentation APKs. The fixture completes manual setup and saves a timed pause and a digest schedule. It verifies that opening the app queues work for the pause deadline and disabling the schedule cancels that work.

```bash
adb -s emulator-5554 shell am instrument --user USER_ID -w -r \
  -e class com.distractionmanager.manager.digest.DigestReconciliationWorkerTest \
  -e runPausedDigestWorkerSmoke true \
  com.distractionmanager.manager.test/androidx.test.runner.AndroidJUnitRunner
```

Replace `USER_ID` with the disposable user's ID. Remove the user after the test.

## Android digest permission recovery

Use a fresh API 33 or newer synthetic emulator with both debug APKs installed. The preparation command creates a channel, saves one synthetic Batch item, and prints `digestMissedAt` and `digestNextAt` as Unix epoch milliseconds.

```bash
adb -s emulator-5554 shell pm grant com.distractionmanager.manager android.permission.POST_NOTIFICATIONS
adb -s emulator-5554 shell am instrument -w -r \
  -e class 'com.distractionmanager.manager.digest.DigestPermissionRecoveryTest#prepareSyntheticBacklogAndScheduleForPermissionToggle' \
  -e prepareDigestPermissionToggle true \
  com.distractionmanager.manager.test/androidx.test.runner.AndroidJUnitRunner
```

1. Revoke notification permission with `adb shell pm revoke` and open the app. Verify `posting_allowed` is false in `shared_prefs/digest_schedule.xml` using `run-as` for the debug package.
2. Force-stop the app before `digestMissedAt`. Wait until that time passes. Grant permission and reopen the app before `digestNextAt`.
3. Verify that no digest appears at relaunch, then observe one summary after `digestNextAt`. The saved Inbox item should remain unread.
4. Run `DigestPermissionRecoveryTest#cleanUpPermissionToggleFixture` with `-e cleanDigestPermissionToggle true` to cancel the fixture's work and remove its summary and channel. Restore the emulator's original permission setting.

## Retention and live time-zone checks

Use the current debug and instrumentation APKs on a dedicated emulator. Complete manual setup before the retention test. Wake and unlock the emulator before the Insights test. The Insights test changes the emulator's time zone and restores it when the test ends.

```bash
adb -s emulator-5554 shell am instrument -w -r \
  -e class com.distractionmanager.manager.settings.InboxRetentionWriteTest \
  -e runRetentionWriteSmoke true \
  com.distractionmanager.manager.test/androidx.test.runner.AndroidJUnitRunner

adb -s emulator-5554 shell am instrument -w -r \
  -e class 'com.distractionmanager.manager.insights.NotificationTodayCoverageTest#systemTimeZoneChangeUpdatesTheOpenCardWithoutAWrite' \
  -e runTimeZoneChangeSmoke true \
  com.distractionmanager.manager.test/androidx.test.runner.AndroidJUnitRunner
```

For a disposable secondary user, add `--user USER_ID` immediately after `am instrument`. Each run should report `OK (1 test)` with a test status of `0`. A status of `-4` means the runner skipped the test.


## Install the Google Play internal test on Samsung

A Play Console publisher must make an internal testing release available before the phone can install it. Use the Google account you intend to use in the Play Store on the Samsung as the tester account.

### On the computer

1. Build and verify the upload bundle using the [Play signing instructions](V1%20Build%20Plan.md#m7--release-validation-and-pilot). Use the registered upload key. Pass an available version code when building, for example `./gradlew :app:bundleRelease -PdistributionVersionCode=2` if Play has already used version code 1.
2. In Play Console, open Distraction Manager and go to **Test and release → Testing → Internal testing**. Under **Testers**, add the tester's Google account to an email list, select the list for this track, and save it.
3. Create an internal release, upload the signed AAB, and roll it out to internal testers. Once the release is available, copy the opt-in link from **Testers** and give it to the tester. [Google Play internal testing instructions](https://support.google.com/googleplay/android-developer/answer/9845334)

### On the Samsung

1. Open the opt-in link using the tester account. Join the test, open the Google Play listing from the page, and tap **Install**.
2. If Play reports a conflict with an existing local build, check whether the existing installation has data you need. Uninstalling that copy clears its local data. Then return to the test link and install the Play build.
3. Open Distraction Manager. In **Set up access** or **Access settings**, tap **Open notification access** and enable Distraction Manager. Return to the app and check that it reports **Allowed · listener connected**.
4. Complete manual setup, turn on **Count notifications**, and generate a fresh test alert from another app. Open **Insights → Notifications today** and check that the observed count increased. The current release supports counting. Automatic holding and digest delivery are still gated.

For release verification, obtain the app signing certificate fingerprint from the publisher's Play signing record and verify the installed split set using the [delivered APK signing check](V1%20Build%20Plan.md#m7--release-validation-and-pilot).

### Verify the APKs installed by Play

With USB debugging connected, use `adb devices -l` to find the Samsung serial. Run these commands in Bash from the repository root. Replace the serial and supply the **app signing certificate** SHA-256 from Play Console. Google Play uses that certificate for the installed APKs.

```bash
set -euo pipefail
serial=YOUR_SAMSUNG_SERIAL
signer=YOUR_PLAY_APP_SIGNING_CERT_SHA256
user_id=$(adb -s "$serial" shell am get-current-user | tr -d '\r')
package_paths=$(adb -s "$serial" shell pm path --user "$user_id" com.distractionmanager.manager | tr -d '\r')
apk_dir=$(mktemp -d)
splits=()
while IFS= read -r entry; do
  [[ "$entry" == package:/* ]] || continue
  remote_path=${entry#package:}
  local_path="$apk_dir/${remote_path##*/}"
  adb -s "$serial" pull "$remote_path" "$local_path"
  [[ "$local_path" == "$apk_dir/base.apk" ]] || splits+=("$local_path")
done <<< "$package_paths"

aapt2="$ANDROID_HOME/build-tools/35.0.0/aapt2"
if [[ -n "${splits[0]:-}" ]]; then
  bash scripts/verify_release_splits.sh "$aapt2" "$signer" "$apk_dir/base.apk" "${splits[@]}"
else
  bash scripts/verify_release_apk.sh "$aapt2" "$apk_dir/base.apk" "$signer"
fi
```
