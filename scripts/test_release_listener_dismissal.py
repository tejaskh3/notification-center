"""Exercise the release dismissal verifier with real Android DEX fixtures."""

import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from zipfile import ZipFile


SCRIPT = Path(__file__).with_name("verify_no_listener_dismissal.sh")
SDK = Path(os.environ["ANDROID_HOME"])
BUILD_TOOLS = SDK / "build-tools" / "35.0.0"
ANDROID_JAR = SDK / "platforms" / "android-36" / "android.jar"


class ReleaseListenerDismissalTest(unittest.TestCase):
    def compile_dex(self, root, instruction):
        source = root / "ListenerFixture.java"
        source.write_text(
            """
            import android.app.NotificationManager;
            import android.service.notification.NotificationListenerService;

            public class ListenerFixture extends NotificationListenerService {
                public void test(NotificationManager manager, String key) {
            """
            + instruction
            + """
                }
            }
            """
        )
        subprocess.run(
            ["javac", "--release", "8", "-classpath", ANDROID_JAR, source],
            check=True,
            cwd=root,
        )
        subprocess.run(
            [
                BUILD_TOOLS / "d8",
                "--lib",
                ANDROID_JAR,
                "--min-api",
                "28",
                "--output",
                root,
                root / "ListenerFixture.class",
            ],
            check=True,
        )
        return root / "classes.dex"

    def verify(self, artifact):
        return subprocess.run(
            ["bash", SCRIPT, BUILD_TOOLS / "dexdump", artifact],
            capture_output=True,
            text=True,
        )

    def test_all_public_listener_removal_calls_fail(self):
        calls = (
            'cancelNotification(key);',
            'cancelNotification("test.app", key, 1);',
            'cancelNotifications(new String[] {key});',
            'cancelAllNotifications();',
            'snoozeNotification(key, 1000L);',
        )
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            for call in calls:
                with self.subTest(call=call):
                    dex = self.compile_dex(root, call)
                    for name, entry in (
                        ("release.apk", "classes2.dex"),
                        ("release.aab", "feature/dex/classes2.dex"),
                    ):
                        artifact = root / name
                        with ZipFile(artifact, "w") as archive:
                            archive.write(dex, entry)
                        result = self.verify(artifact)
                        self.assertEqual(1, result.returncode, result.stderr)
                        self.assertIn(
                            f"contains a notification listener dismissal call in {entry}",
                            result.stderr,
                        )

    def test_app_owned_notification_cancel_is_allowed(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            dex = self.compile_dex(root, 'manager.cancel(key, 1);')
            artifact = root / "release.apk"
            with ZipFile(artifact, "w") as archive:
                archive.write(dex, "classes.dex")
            result = self.verify(artifact)
            self.assertEqual(0, result.returncode, result.stderr)

    def test_artifact_without_dex_fails(self):
        with tempfile.TemporaryDirectory() as scratch:
            artifact = Path(scratch) / "release.aab"
            with ZipFile(artifact, "w") as archive:
                archive.writestr("BundleConfig.pb", b"")
            result = self.verify(artifact)
            self.assertEqual(1, result.returncode, result.stderr)
            self.assertIn("has no DEX files to check", result.stderr)


if __name__ == "__main__":
    unittest.main()
