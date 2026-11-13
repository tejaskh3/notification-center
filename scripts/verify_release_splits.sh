#!/usr/bin/env bash
set -euo pipefail

if [[ $# -lt 4 ]]; then
    echo "Usage: bash scripts/verify_release_splits.sh AAPT2 SIGNER_SHA256 BASE_APK SPLIT_APK..." >&2
    exit 2
fi

aapt2=$1
signer=$2
base=$3
shift 3
scripts_dir=$(dirname "${BASH_SOURCE[0]}")
build_tools=$(dirname "$aapt2")
source "$scripts_dir/apk_signing.sh"

package_line() {
    "$aapt2" dump badging "$1" | awk '/^package: / { print }'
}

expected_app=com.distractionmanager.manager
base_package=$(package_line "$base")
version=$(sed -n "s/.* versionCode='\([0-9][0-9]*\)'.*/\1/p" <<< "$base_package")
if [[ "$base_package" != "package: name='$expected_app' "* || "$base_package" == *" split="* || -z "$version" ]]; then
    echo "Expected the Distraction Manager base APK as the first APK" >&2
    exit 1
fi

bash "$scripts_dir/verify_release_apk.sh" "$aapt2" "$base" "$signer"

seen_splits=()
has_native_split=false
total_bytes=$(wc -c < "$base")
for apk in "$@"; do
    package=$(package_line "$apk")
    split=$(sed -n "s/.* split='\(config\.[^']*\)'.*/\1/p" <<< "$package")
    if [[ "$package" != "package: name='$expected_app' versionCode='$version' "* || -z "$split" ]]; then
        echo "Expected a configuration split for $expected_app version $version: $apk" >&2
        exit 1
    fi
    for previous in "${seen_splits[@]:-}"; do
        if [[ "$split" == "$previous" ]]; then
            echo "Duplicate configuration split: $split" >&2
            exit 1
        fi
    done
    seen_splits+=("$split")

    verify_apk_signer "$build_tools/apksigner" "$apk" "$signer"
    permissions=$("$aapt2" dump permissions "$apk")
    if grep -Eq "name='android\.permission\.(INTERNET|POST_NOTIFICATIONS)'" <<< "$permissions"; then
        echo "Release split declares a prohibited permission: $split" >&2
        exit 1
    fi
    "$build_tools/zipalign" -c -P 16 4 "$apk"
    python3 "$scripts_dir/verify_elf_alignment.py" "$apk"
    entries=$(unzip -Z1 "$apk")
    # Configuration splits should carry only resources or native libraries.
    if grep -Eq '^classes[0-9]*\.dex$' <<< "$entries"; then
        echo "Release configuration split contains DEX code: $split" >&2
        exit 1
    fi
    if grep -Eq '^lib/[^/]+/[^/]+\.so$' <<< "$entries"; then
        has_native_split=true
    fi
    split_bytes=$(wc -c < "$apk")
    total_bytes=$((total_bytes + split_bytes))
done

if [[ "$has_native_split" != true ]]; then
    echo "Release set is missing a native library split" >&2
    exit 1
fi
if (( total_bytes >= 10000000 )); then
    echo "Release split set is $total_bytes bytes and exceeds the under-10-MB budget" >&2
    exit 1
fi
echo "Release base and ${#seen_splits[@]} configuration splits passed verification ($total_bytes bytes)"
