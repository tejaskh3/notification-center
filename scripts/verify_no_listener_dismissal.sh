#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C

if [[ $# -ne 2 ]]; then
    echo "Usage: bash scripts/verify_no_listener_dismissal.sh DEXDUMP RELEASE_APK_OR_AAB" >&2
    exit 2
fi

dexdump=$1
artifact=$2
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
entries=$(unzip -Z1 "$artifact")
dex_entries=$(awk '/^classes[0-9]*\.dex$/ || /^[^\/]+\/dex\/classes[0-9]*\.dex$/ { print }' <<< "$entries")
if [[ -z "$dex_entries" ]]; then
    echo "Release artifact has no DEX files to check" >&2
    exit 1
fi

while IFS= read -r dex_entry; do
    unzip -p "$artifact" "$dex_entry" > "$scratch/classes.dex"
    calls=$("$dexdump" -d "$scratch/classes.dex" | awk '
        /\|[[:xdigit:]]+: invoke-/ {
            if ($0 ~ /\.cancelNotification:\(Ljava\/lang\/String;\)V/ ||
                $0 ~ /\.cancelNotification:\(Ljava\/lang\/String;Ljava\/lang\/String;I\)V/ ||
                $0 ~ /\.cancelNotifications:\(\[Ljava\/lang\/String;\)V/ ||
                $0 ~ /\.cancelAllNotifications:\(\)V/ ||
                $0 ~ /\.snoozeNotification:\(Ljava\/lang\/String;J\)V/) print
        }
    ')
    if [[ -n "$calls" ]]; then
        echo "Release artifact contains a notification listener dismissal call in $dex_entry" >&2
        printf '%s\n' "$calls" >&2
        exit 1
    fi
done <<< "$dex_entries"

echo "Release artifact has no direct notification listener dismissal calls"
