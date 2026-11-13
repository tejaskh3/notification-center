#!/usr/bin/env bash
set -euo pipefail

if [[ $# -lt 2 || $# -gt 3 ]]; then
    echo "Usage: bash scripts/verify_release_bundle.sh BUNDLETOOL_JAR RELEASE_AAB [UPLOAD_SIGNER_SHA256]" >&2
    exit 2
fi

bundletool=$1
bundle=$2
scripts_dir=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
dexdump="${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}/build-tools/35.0.0/dexdump"
java -jar "$bundletool" validate --bundle="$bundle" >/dev/null
java -jar "$bundletool" dump config --bundle="$bundle" | python3 -c '
import json
import sys

config = json.load(sys.stdin)
native = config.get("optimizations", {}).get("uncompressNativeLibraries", {})
if native.get("enabled") is not True or native.get("alignment") != "PAGE_ALIGNMENT_16K":
    sys.exit("Release bundle must request uncompressed native libraries with PAGE_ALIGNMENT_16K")
print("Release bundle passed validation and requests 16 KB alignment for uncompressed native libraries")
'

python3 - "$bundletool" "$bundle" <<'PYTHON'
import subprocess
import sys
import xml.etree.ElementTree as ET
from zipfile import ZipFile

bundletool, bundle = sys.argv[1:]
with ZipFile(bundle) as archive:
    modules = sorted({
        entry.split("/")[0]
        for entry in archive.namelist()
        if entry.count("/") == 2 and entry.endswith("/manifest/AndroidManifest.xml")
    })

if "base" not in modules:
    sys.exit("Release bundle is missing its base manifest")

android = "{http://schemas.android.com/apk/res/android}"
prohibited = {"android.permission.INTERNET", "android.permission.POST_NOTIFICATIONS"}
for module in modules:
    manifest = ET.fromstring(subprocess.check_output([
        "java", "-jar", bundletool, "dump", "manifest", f"--bundle={bundle}", f"--module={module}",
    ]))
    for element in manifest:
        if element.tag not in {"uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m"}:
            continue
        permission = element.get(android + "name")
        if permission in prohibited:
            sys.exit(f"Release bundle module {module} declares {permission}")
    if module == "base":
        application = manifest.find("application")
        if application is None or application.get(android + "allowBackup") != "false":
            sys.exit("Release bundle must explicitly disable application backup")
        for attribute, resource in (
            ("fullBackupContent", "legacy_backup_exclusions"),
            ("dataExtractionRules", "backup_exclusions"),
        ):
            if application.get(android + attribute) != f"@xml/{resource}":
                sys.exit(f"Release bundle must reference @xml/{resource} from {attribute}")
print("Release bundle manifests passed permission and backup wiring checks")
PYTHON

bash "$scripts_dir/verify_no_listener_dismissal.sh" "$dexdump" "$bundle"

if [[ $# -eq 3 ]]; then
    java "$scripts_dir/VerifyBundleSigner.java" "$bundle" "$3"
fi
