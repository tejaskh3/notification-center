#!/usr/bin/env bash
set -euo pipefail

serial=${1:?Provide the emulator serial}
port=${2:-5037}
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || { echo "Use a synthetic emulator." >&2; exit 2; }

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
        "${adb[@]}" shell pm revoke "$app" "$permission"
    fi
}
trap cleanup EXIT

sdk=$("${adb[@]}" shell getprop ro.build.version.sdk | tr -d '\r')
if [[ "$sdk" -ge 33 ]] && ! "${adb[@]}" shell dumpsys package "$app" | grep "$permission: granted=true" >/dev/null; then
    "${adb[@]}" shell pm grant "$app" "$permission"
    restore_permission=true
fi

for after_post in false true; do
    token="$(uuidgen)"
    arguments=(-w -r -e class "$test_class" -e digestCrashToken "$token" -e digestCrashAfterPost "$after_post")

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
