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

manifest=$("$aapt2" dump xmltree "$apk" --file AndroidManifest.xml)
android_namespace='http://schemas\.android\.com/apk/res/android'
if ! grep -Eq "A: ${android_namespace}:allowBackup\(0x[[:xdigit:]]+\)=false$" <<< "$manifest"; then
    echo "Release APK must explicitly disable application backup" >&2
    exit 1
fi

resources=$("$aapt2" dump resources "$apk")
for backup_attribute in fullBackupContent dataExtractionRules; do
    case "$backup_attribute" in
        fullBackupContent) expected_resource=legacy_backup_exclusions ;;
        dataExtractionRules) expected_resource=backup_exclusions ;;
    esac
    resource_id=$(awk -v name="xml/$expected_resource" '$1 == "resource" && $3 == name { print $2 }' <<< "$resources")
    if [[ -z "$resource_id" ]] ||
        ! grep -Eq "A: ${android_namespace}:${backup_attribute}\(0x[[:xdigit:]]+\)=@${resource_id}$" <<< "$manifest"; then
        echo "Release APK must link $backup_attribute to xml/$expected_resource" >&2
        exit 1
    fi
done

bytes=$(wc -c < "$apk")
bytes=${bytes//[[:space:]]/}
if (( bytes >= 10000000 )); then
    echo "Release APK is $bytes bytes and exceeds the under-10-MB budget" >&2
    exit 1
fi

echo "Release APK passed permission, backup manifest, and size checks ($bytes bytes)"
