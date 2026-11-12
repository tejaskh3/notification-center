"""Regression checks for the release DEX dismissal policy; uses synthetic disassembler output."""
import pathlib
import subprocess
import tempfile
import unittest
import zipfile

SCRIPT = pathlib.Path(__file__).with_name("verify_no_listener_dismissal.sh")
OWNER = "Lcom/distractionmanager/manager/capture/MuteNotificationDismissal;"
CALL = "Landroid/service/notification/NotificationListenerService;.cancelNotification:(Ljava/lang/String;)V"


def disassembly(owner=OWNER, call=CALL):
    return f"Class descriptor  : '{owner}'\n000000: |0000: invoke-virtual {{v0, v1}}, {call}\n"


class ListenerDismissalPolicyTest(unittest.TestCase):
    def verify(self, output):
        with tempfile.TemporaryDirectory() as temporary:
            root = pathlib.Path(temporary)
            artifact = root / "release.aab"
            with zipfile.ZipFile(artifact, "w") as bundle:
                bundle.writestr("base/dex/classes.dex", b"fixture")
            dumper = root / "dexdump"
            dumper.write_text("#!/bin/sh\ncat <<'DEX'\n" + output + "DEX\n")
            dumper.chmod(0o700)
            return subprocess.run(["bash", str(SCRIPT), str(dumper), str(artifact)], capture_output=True).returncode

    def test_single_mute_boundary_is_allowed(self):
        self.assertEqual(0, self.verify(disassembly()))

    def test_missing_boundary_fails(self):
        self.assertNotEqual(0, self.verify(""))

    def test_another_owner_fails(self):
        self.assertNotEqual(0, self.verify(disassembly("Lother/Listener;")))

    def test_duplicate_boundary_fails(self):
        self.assertNotEqual(0, self.verify(disassembly() + disassembly()))

    def test_bulk_and_snooze_fail_even_inside_boundary(self):
        for call in ["cancelAllNotifications:()V", "cancelNotifications:([Ljava/lang/String;)V", "snoozeNotification:(Ljava/lang/String;J)V"]:
            with self.subTest(call=call):
                self.assertNotEqual(0, self.verify(disassembly(call="Landroid/service/notification/NotificationListenerService;." + call)))


if __name__ == "__main__":
    unittest.main()
