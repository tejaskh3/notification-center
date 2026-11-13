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

bash "$scripts_dir/verify_no_listener_dismissal.sh" "$dexdump" "$bundle"

if [[ $# -eq 3 ]]; then
    java "$scripts_dir/VerifyBundleSigner.java" "$bundle" "$3"
fi
