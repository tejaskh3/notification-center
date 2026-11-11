#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 ]]; then
    echo "Usage: bash scripts/verify_release_bundle.sh BUNDLETOOL_JAR RELEASE_AAB" >&2
    exit 2
fi

bundletool=$1
bundle=$2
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
