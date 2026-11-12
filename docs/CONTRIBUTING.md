# Contributing to Distraction Manager

Follow the [Android setup guide](Android%20Setup.md) to install JDK 17 and the pinned Android SDK components. Check the [V1 build plan](V1%20Build%20Plan.md) and [product decisions](V1%20Product%20Decisions.md) before changing a notification rule or release behavior.

## Make and verify a change

1. Start a short-lived branch from current `origin/main`. Use a name scoped to the area, such as `inbox/search`.
2. Keep each pull request to one reviewable change. Read the [repository rules](../AGENTS.md) for code review, capture safety, and the merge workflow.
3. Exercise the change through its normal entry point. Use JVM tests for policy and time calculations, Android instrumentation for Room and platform behavior, and a physical device for notification presentation or OEM recovery.
4. In the pull request, describe the behavior change, the commands and devices you used, and any validation still pending. Preserve the pull request record and remove its branch after merge.

Run the Android CI checks from the repository root:

```sh
./gradlew ktlintCheck lintDebug :domain:check testDebugUnitTest assembleDebug :app:assembleDebugAndroidTest
```

For an instrumentation run, replace `SERIAL` with the device shown by `adb devices -l`:

```sh
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s SERIAL shell am instrument -w com.distractionmanager.manager.test/androidx.test.runner.AndroidJUnitRunner
```

Use a disposable emulator user or dedicated test device for trials that change Android permissions or exercise synthetic notifications.

## Report a detector failure

Use the [notification detector issue template](../.github/ISSUE_TEMPLATE/notification-detector.md). Describe the affected app and version, Android device and version, rule settings, and observed delivery. For a potentially important alert, include whether it was delayed, missing from the shade, or visible in the Inbox.

Use synthetic content or a sanitized description of which notification fields were present. Keep real message text, identities, notification keys, account details, verification codes, screenshots of personal notifications, and raw device logs out of issues, tests, and pull requests.
