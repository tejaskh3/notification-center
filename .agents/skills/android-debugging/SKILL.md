---
name: android-debugging
description: >
  Use when debugging Android issues in Distraction Manager, including notification listener disconnects,
  failed cancellation, device-specific behavior, crashes, and performance regressions.
---

# Android Debugging

Reproduce the issue and trace observed behavior across the relevant boundaries. Consult the project build plan for physical-device acceptance.

For the notification spike, use a synthetic source, record the device and OS, and filter Logcat by the app's debug tag. Record only a trial ID, timestamps, connection state and outcome codes. Keep notification text, identities and usage details out of logs and test artifacts. Observe shade, heads-up, sound and vibration separately. Collect full bug reports or UI dumps only on a synthetic test environment where they cannot capture personal data.

## ANRs

ANR traces are `/data/anr/anr_*` files on current releases (a single `traces.txt` only on old ones): `adb shell ls /data/anr`, then `adb pull /data/anr/<filename>`; without root, capture `adb bugreport`. For triaging the dump, use Google's [`anr-audit-and-fix`](https://github.com/android/skills/tree/main/performance/anr-audit-and-fix) skill (`android skills add anr-audit-and-fix`).

## Performance regressions

**Measure before you fix.** For performance regressions, logs usually mislead — capture a *baseline* measurement before changing anything, then bisect against it. A trace tells you where time goes; only a comparison against a known-good baseline tells you what actually regressed.

To record and query a Perfetto trace, use Google's [`android-profiler`](https://github.com/android/skills/tree/main/profilers/android-profiler) skill (`android skills list` to check for a local install; `android skills add android-profiler` otherwise).

## R8 / ProGuard — obfuscated stack traces

Release crash stack traces are obfuscated. Decode them with the mapping file generated at build time.

```bash
# R8 retrace ships in the SDK command-line tools (cmdline-tools/<version>/bin/)
retrace mapping.txt crash.txt
```

Mapping files are in `app/build/outputs/mapping/<variant>/mapping.txt`. Always archive them alongside release builds.

If a class is unexpectedly removed or renamed, add a `-keep` rule in `proguard-rules.pro` and verify with:

```bash
./gradlew :app:assembleRelease
# Then inspect: app/build/outputs/mapping/release/usage.txt (removed) and seeds.txt (kept)
```

## Runtime UI inspection

When a bug is visual (wrong element state, missing content, overlap), dump the layout tree directly instead of reasoning from a screenshot:

```bash
# Full layout tree as JSON — search by class/text/bounds instead of parsing an image
android layout --pretty

# Target a specific device, write to file
android layout --device=emulator-5554 -o layout.json
```

Prefer `android layout` over `adb screencap` whenever the question is "what is the UI state?" rather than "what does it look like?". The JSON tree is grep-able; to see what changed between two states, write each dump with `-o` and diff the files.

## Compose recomposition bugs

Use the [upstream Compose performance reference](https://github.com/rcosteira79/android-skills/blob/fa39ae26f224fac45b32280f66ac839ae57b4c64/plugins/android-skills/skills/compose/references/performance.md) when diagnosing recomposition. Check for parameters that get a new instance on each recomposition before adding memoization.

## Multi-component evidence

For a path spanning listener, repository and UI, use the same synthetic trial ID at each boundary. Include callback, commit and cancellation timestamps where relevant, then remove temporary logging once the issue is understood.
