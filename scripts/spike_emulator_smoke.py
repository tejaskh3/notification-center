#!/usr/bin/env python3
"""Exercise the two debug APKs on a dedicated, booted Android 16 emulator."""

import argparse
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
MANAGER = "com.distractionmanager.manager"
SOURCE = "com.distractionmanager.spikesource"
LISTENER = f"{MANAGER}/.SpikeNotificationListener"
WINDOW = "/data/local/tmp/distraction-manager-spike-window.xml"


class Emulator:
    def __init__(self, serial):
        self.serial = serial
        self.user = self.adb("shell", "am", "get-current-user").strip()

    def adb(self, *args):
        return subprocess.check_output(
            ["adb", "-s", self.serial, *args], cwd=ROOT, text=True, timeout=40
        )

    def launch(self, package, activity):
        self.adb("shell", "am", "start", "-W", "--user", self.user, "-n", f"{package}/.{activity}")

    def nodes(self):
        self.adb("shell", "uiautomator", "dump", WINDOW)
        return ET.fromstring(self.adb("shell", "cat", WINDOW)).iter("node")

    def tap(self, label):
        for node in self.nodes():
            if node.get("text") == label:
                left, top, right, bottom = map(int, re.findall(r"\d+", node.attrib["bounds"]))
                self.adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
                return
        raise AssertionError(f"Missing control: {label}")

    def logs(self):
        return self.adb("logcat", "-d", "-s", "CaptureSpike:I")

    def source_keys(self):
        lines = self.adb("shell", "cmd", "notification", "list").splitlines()
        return [line.strip() for line in lines if line.strip().startswith(f"{self.user}|{SOURCE}|")]

    def post(self):
        self.tap("Post now")
        for node in self.nodes():
            match = re.fullmatch(r"Requested post for trial (\d+)\. Check the Android shade\.", node.get("text", ""))
            if match:
                return match.group(1)
        raise AssertionError("The synthetic source did not report a post")

    def assert_inbox(self, trial, expected):
        self.tap("Refresh saved trials")
        statuses = [node.get("text", "") for node in self.nodes() if node.get("text", "").startswith("Mode:")]
        if len(statuses) != 1 or (trial in statuses[0].splitlines()) != expected:
            raise AssertionError(f"Unexpected inbox state for trial {trial}: {statuses}")

    def trial_events(self, trial):
        return [line for line in self.logs().splitlines() if f"trial={trial} " in line]

    def set_listener_access(self, enabled):
        marker = "listener_connected" if enabled else "listener_disconnected"
        previous_count = self.logs().count(marker)
        action = "allow_listener" if enabled else "disallow_listener"
        self.adb("shell", "cmd", "notification", action, LISTENER, self.user)
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            if self.logs().count(marker) > previous_count:
                return
            time.sleep(0.5)
        raise AssertionError(f"No new {marker} event")

    def prepare(self):
        if self.adb("shell", "getprop", "ro.build.version.sdk").strip() != "36":
            raise AssertionError("This smoke test expects an Android 16 (API 36) emulator")
        if self.adb("shell", "getprop", "sys.boot_completed").strip() != "1":
            raise AssertionError("Wait for the emulator to finish booting")
        self.adb("shell", "wm", "dismiss-keyguard")
        self.adb("install", "--no-incremental", "--user", self.user, "-r", "app/build/outputs/apk/debug/app-debug.apk")
        self.adb("install", "--no-incremental", "--user", self.user, "-r", "spike-source/build/outputs/apk/debug/spike-source-debug.apk")
        self.adb("shell", "pm", "grant", "--user", self.user, SOURCE, "android.permission.POST_NOTIFICATIONS")
        self.adb("shell", "cmd", "notification", "disallow_listener", LISTENER, self.user)
        self.set_listener_access(True)


def require_order(events, labels):
    cursor = iter(events)
    for label in labels:
        if not any(label in event for event in cursor):
            raise AssertionError(f"Missing {label} in expected order: {events}")


def exercise_mode(emulator, mode):
    emulator.launch(MANAGER, "SpikeActivity")
    emulator.tap(mode)
    emulator.launch(SOURCE, "SyntheticSourceActivity")
    emulator.tap("Clear test notification")
    trial = emulator.post()
    events = emulator.trial_events(trial)

    if mode == "Hold":
        require_order(
            events,
            (
                "callback",
                "commit",
                "cancel_requested",
                "removed_reason_10",
                "removal_evidence_LISTENER_REMOVAL_MATCHED_REQUEST",
            ),
        )
        if emulator.source_keys():
            raise AssertionError(f"Held trial {trial} is still active")
        emulator.adb("shell", "am", "force-stop", "--user", emulator.user, MANAGER)
    else:
        require_order(events, ("callback", "left_to_android"))
        if not emulator.source_keys() or any("commit" in line or "cancel_requested" in line for line in events):
            raise AssertionError(f"{mode} trial {trial} was not left to Android: {events}")

    emulator.launch(MANAGER, "SpikeActivity")
    emulator.assert_inbox(trial, mode == "Hold")
    print(f"PASS {mode}", flush=True)


def exercise_revoke_and_recover(emulator):
    emulator.launch(MANAGER, "SpikeActivity")
    emulator.tap("Hold")
    emulator.set_listener_access(False)

    emulator.launch(SOURCE, "SyntheticSourceActivity")
    emulator.tap("Clear test notification")
    revoked_trial = emulator.post()
    if not emulator.source_keys() or emulator.trial_events(revoked_trial):
        raise AssertionError("The listener processed a notification after access was revoked")

    emulator.set_listener_access(True)
    exercise_mode(emulator, "Hold")
    emulator.assert_inbox(revoked_trial, False)
    print("PASS access revocation and recovery", flush=True)


def exercise_same_key_replacement(emulator):
    emulator.launch(MANAGER, "SpikeActivity")
    emulator.tap("Hold with delayed cancellation")
    emulator.launch(SOURCE, "SyntheticSourceActivity")
    emulator.tap("Clear test notification")
    first = emulator.post()
    require_order(emulator.trial_events(first), ("callback", "commit"))
    original_keys = emulator.source_keys()
    if len(original_keys) != 1:
        raise AssertionError(f"Expected one active source key for trial {first}")

    replacement = emulator.post()
    if replacement == first or emulator.source_keys() != original_keys:
        raise AssertionError("The source did not replace the first trial on the same active key")

    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        first_events = emulator.trial_events(first)
        replacement_events = emulator.trial_events(replacement)
        if (
            any("cancel_skipped_stale" in event for event in first_events)
            and any("removed_reason_10" in event for event in replacement_events)
            and not emulator.source_keys()
        ):
            break
        time.sleep(0.5)
    else:
        raise AssertionError(f"Replacement did not settle: {first_events}, {replacement_events}")

    require_order(first_events, ("callback", "commit", "cancel_skipped_stale"))
    if any("cancel_requested" in event for event in first_events):
        raise AssertionError(f"Trial {first} requested cancellation after it was replaced")
    require_order(
        replacement_events,
        ("callback", "commit", "cancel_requested", "removed_reason_10"),
    )
    emulator.launch(MANAGER, "SpikeActivity")
    emulator.assert_inbox(first, True)
    emulator.assert_inbox(replacement, True)
    print("PASS same-key replacement before the generation check", flush=True)


def exercise_chat_metadata(emulator):
    emulator.launch(SOURCE, "SyntheticSourceActivity")
    emulator.tap("Clear test notification")
    for step, marker in ((1, "chat_fixture_first"), (2, "chat_fixture_comparison")):
        previous_count = emulator.logs().count(marker)
        emulator.adb(
            "shell", "am", "start", "-W", "--user", emulator.user, "--activity-single-top",
            "-n", f"{SOURCE}/.SyntheticSourceActivity",
            "--ei", f"{SOURCE}.CHAT_STEP", str(step),
        )
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline:
            events = [line for line in emulator.logs().splitlines() if marker in line]
            if len(events) > previous_count:
                break
            time.sleep(0.5)
        else:
            raise AssertionError(f"No new {marker} event")
        expected = (
            ("explicitGroup=true", "lastCurrentHasSenderKey=true")
            if step == 1
            else ("shortcut=SAME", "lastCurrentSenderKey=SAME", "lastCurrentSenderUri=UNAVAILABLE")
        )
        if not all(field in events[-1] for field in expected):
            raise AssertionError(f"Unexpected sanitized chat event: {events[-1]}")
        keys = emulator.source_keys()
        if len(keys) != 1 or not keys[0].startswith(f"{emulator.user}|{SOURCE}|2|"):
            raise AssertionError("The synthetic chat fixture did not stay active in Android")
    emulator.tap("Clear test notification")
    print("PASS sanitized chat metadata through the Android listener", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="ADB serial of a dedicated emulator")
    args = parser.parse_args()
    if not re.fullmatch(r"emulator-\d+", args.serial):
        parser.error("This test requires a dedicated emulator serial")

    emulator = Emulator(args.serial)
    emulator.prepare()
    for mode in ("Instant", "Hold", "Inject evaluation failure", "Inject save rollback"):
        exercise_mode(emulator, mode)
    exercise_revoke_and_recover(emulator)
    exercise_same_key_replacement(emulator)
    exercise_chat_metadata(emulator)


if __name__ == "__main__":
    main()
