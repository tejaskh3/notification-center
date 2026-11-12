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

allowed_calls=0
while IFS= read -r dex_entry; do
    unzip -p "$artifact" "$dex_entry" > "$scratch/classes.dex"
    calls=$("$dexdump" -d "$scratch/classes.dex" | awk '
        /Class descriptor/ { owner = $NF }
        /\|[[:xdigit:]]+: invoke-/ {
            if ($0 ~ /\.cancelNotification:\(Ljava\/lang\/String;\)V/ ||
                $0 ~ /\.cancelNotification:\(Ljava\/lang\/String;Ljava\/lang\/String;I\)V/ ||
                $0 ~ /\.cancelNotifications:\(\[Ljava\/lang\/String;\)V/ ||
                $0 ~ /\.cancelAllNotifications:\(\)V/ ||
                $0 ~ /\.snoozeNotification:\(Ljava\/lang\/String;J\)V/) {
                if (owner ~ /Lcom\/distractionmanager\/manager\/capture\/MuteNotificationDismissal;/ &&
                    $0 ~ /Landroid\/service\/notification\/NotificationListenerService;\.cancelNotification:\(Ljava\/lang\/String;\)V/) {
                    print "ALLOWED_MUTE"
                } else print
            }
        }
    ')
    count=$(awk '$0 == "ALLOWED_MUTE" { n++ } END { print n+0 }' <<< "$calls")
    allowed_calls=$((allowed_calls + count))
    unexpected=$(awk '$0 != "ALLOWED_MUTE" && NF' <<< "$calls")
    if [[ -n "$unexpected" ]]; then
        echo "Release artifact contains a notification listener dismissal call in $dex_entry" >&2
        printf '%s\n' "$unexpected" >&2
        exit 1
    fi
done <<< "$dex_entries"

if [[ "$allowed_calls" -ne 1 ]]; then
    echo "Expected exactly one inspected Mute dismissal boundary, found $allowed_calls" >&2
    exit 1
fi
echo "Release artifact permits only the single Mute dismissal boundary; no bulk cancellation or snoozing"
