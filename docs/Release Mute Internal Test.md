# Mute: next Play Internal test

Version: **0.1.1**, Android version code **2** (higher than the installed code 1).

## What changed

The release listener previously only recorded optional Insights counts. It now also processes fresh per-app Mute notifications independently of that counting setting. Safety, Pause and app Always Allow run before saving. The normal Room/FTS transaction saves an unread Inbox copy with `MUTE` / `INBOX_ONLY`; only after commit and a final current-alert check can the listener request dismissal. Nothing writes independently confirmed removal evidence or queues these rows for a digest.

Sources with saved person exceptions pass through until a release identity adapter exists. Existing alerts at reconnect, other profiles, the manager's own alerts, missing content, group summaries, ongoing/non-clearable alerts, Instant and Batch pass through. Failed evaluation, storage, or freshness checks leave the original alone. Failed dismissal preserves the saved copy.

The Android API cancels by key without an atomic generation comparison. A source replacement can race the last check. A callback or disappearance does not identify the actor. Mute cannot undo a sound or banner that occurred before the listener callback.

## Build and local verification

In Cloud, source `/workspace/setup/android-env.sh`, then use the existing checkout:

```sh
./gradlew --no-daemon --max-workers=3 ktlintCheck lintDebug :domain:check \
  :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease :app:bundleRelease \
  :app:assembleDebugAndroidTest
python3 scripts/test_verify_listener_dismissal.py
bash scripts/verify_release_apk.sh "$ANDROID_HOME/build-tools/35.0.0/aapt2" \
  app/build/outputs/apk/release/app-release-unsigned.apk
bash scripts/verify_release_bundle.sh "$BUNDLETOOL_JAR" \
  app/build/outputs/bundle/release/app-release.aab
bash scripts/verify_no_listener_dismissal.sh "$ANDROID_HOME/build-tools/35.0.0/dexdump" \
  app/build/outputs/bundle/release/app-release.aab
```

The tests in `MuteCaptureTest` use the same main-source coordinator as the release listener, not the debug spike. They exercise commit-before-request, null/failed saves, evaluation and request exceptions, cancellation, safety, Always Allow, Pause, mode changes and stale work. Android integration is a separate check: `MuteInboxPersistenceTest` reopens the real Room database inside the request callback, checks FTS and `INBOX_ONLY`, and injects a SQLite abort to prove rollback never requests dismissal. Its APK builds in Cloud; executing it requires a connected Android target.

## Sign on the laptop

Download the unsigned AAB from `app/build/outputs/bundle/release/app-release.aab`. Keep the existing upload keystore on the laptop. From a checkout of this branch on the laptop, sign a **copy**:

```sh
jarsigner -keystore "$UPLOAD_KEYSTORE" \
  -signedjar distraction-manager-0.1.1-code2-signed.aab \
  app-release.aab "$UPLOAD_KEY_ALIAS"
bash scripts/verify_release_bundle.sh "$BUNDLETOOL_JAR" \
  distraction-manager-0.1.1-code2-signed.aab "$UPLOAD_CERT_SHA256"
```

Use the expected upload certificate fingerprint from the existing Play upload-key record. Enter passwords only in the local tool prompt. Bundletool 1.18.3 and its pinned SHA-256 are in the Android CI workflow. Cloud keeps no upload key and performs no Play upload or publication.

After verification, manually upload the signed code 2 bundle to the existing Play Internal track. Install the Play-delivered update, rather than a locally debug-signed APK, over code 1 to retain rules and data. Verify that Play reports code 2; use the **app signing** certificate, rather than the upload certificate, when verifying delivered APKs.

## Phone test still required

Use synthetic or non-sensitive notifications and record Inbox and Android shade state independently:

1. Keep Instagram set to Mute, reconnect notification access, and post a **fresh** alert. Verify the Inbox copy and shade dismissal; restart the manager and verify the copy remains unread. Repeat with Insights counting off.
2. Enable app Always Allow, then separately Pause. Fresh alerts must stay in Android and produce no new Mute copy. Disable each exception and retest Mute.
3. Verify Instant and Batch remain pass-through under this scoped change. Confirm Mute items never enter a digest; confirmed-hold counts remain unavailable.
4. Exercise verification-code text, calls, alarms, ongoing navigation and group summaries. Protected or uncertain sensitive alerts must remain visible.
5. Revoke/regrant access, restart the app, rapidly replace an alert on the same key, and have the source remove it. Existing reconnect alerts must not be retroactively muted. Inspect each newer notification and saved copy for loss or duplication.
6. Record initial sound/banner, screen-off and OEM recovery separately. Do not describe a removal callback as proof this app caused removal, or promise that listener-based Mute prevents the initial alert.

Do not mark the phone or store-delivery checks passed based on JVM tests or bundle inspection. The production build contains no fault-injection controls; storage/evaluation failures are exercised by automated tests.
