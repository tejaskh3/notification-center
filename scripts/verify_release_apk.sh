#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 ]]; then
    echo "Usage: bash scripts/verify_release_apk.sh AAPT2 RELEASE_APK" >&2
    exit 2
fi

aapt2=$1
apk=$2
permissions=$("$aapt2" dump permissions "$apk")
if grep -Fq "name='android.permission.INTERNET'" <<< "$permissions"; then
    echo "Release APK declares android.permission.INTERNET" >&2
    exit 1
fi

bytes=$(wc -c < "$apk")
bytes=${bytes//[[:space:]]/}
if (( bytes >= 10000000 )); then
    echo "Release APK is $bytes bytes and exceeds the under-10-MB budget" >&2
    exit 1
fi

echo "Release APK passed permission and size checks ($bytes bytes)"
