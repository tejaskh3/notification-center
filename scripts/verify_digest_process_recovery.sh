#!/usr/bin/env bash
set -euo pipefail

serial=${1:?Provide the emulator serial}
port=${2:-5037}
user_id=${3:-0}
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || { echo "Use a synthetic emulator." >&2; exit 2; }

[[ "$user_id" =~ ^[0-9]+$ ]] || { echo "Provide a numeric emulator user ID." >&2; exit 2; }

adb=(adb -P "$port" -s "$serial")
app=com.distractionmanager.manager
runner="$app.test/androidx.test.runner.AndroidJUnitRunner"
test_class="$app.digest.DigestProcessRecoveryTest"
permission=android.permission.POST_NOTIFICATIONS
restore_permission=false
log="$(mktemp)"

cleanup() {
    rm -f "$log"
    if [[ "$restore_permission" == true ]]; then
        "${adb[@]}" shell pm revoke --user "$user_id" "$app" "$permission"
    fi
}
trap cleanup EXIT

sdk=$("${adb[@]}" shell getprop ro.build.version.sdk | tr -d '\r')
if [[ "$sdk" -ge 33 ]]; then
    permission_state=$(
        "${adb[@]}" shell dumpsys package "$app" | awk -v target="$user_id:" -v permission="$permission:" '
            $1 == "User" { selected = ($2 == target) }
            selected && $1 == permission { sub(/,$/, "", $2); print $2 }
        '
    )
    case "$permission_state" in
        granted=true) ;;
        granted=false)
            "${adb[@]}" shell pm grant --user "$user_id" "$app" "$permission"
            restore_permission=true
            ;;
        *) echo "Could not read notification permission for emulator user $user_id." >&2; exit 1 ;;
    esac
fi

for after_post in false true; do
    token="$(uuidgen)"
    arguments=(--user "$user_id" -w -r -e class "$test_class" -e digestCrashToken "$token" -e digestCrashAfterPost "$after_post")

    # A process killed by the fixture may produce a nonzero adb exit status.
    "${adb[@]}" shell am instrument "${arguments[@]}" -e digestCrashPhase crash "$runner" >"$log" || true
    if ! grep -q 'Process crashed' "$log"; then
        cat "$log"
        exit 1
    fi

    "${adb[@]}" shell am instrument "${arguments[@]}" -e digestCrashPhase recover "$runner" >"$log"
    cat "$log"
    grep -q 'OK (1 test)' "$log"
done
