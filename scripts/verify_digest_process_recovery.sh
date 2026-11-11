#!/usr/bin/env bash
set -euo pipefail

serial=${1:?Provide the emulator serial}
port=${2:-5037}
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || { echo "Use a synthetic emulator." >&2; exit 2; }

adb=(adb -P "$port" -s "$serial")
app=com.distractionmanager.manager
runner="$app.test/androidx.test.runner.AndroidJUnitRunner"
test_class="$app.digest.DigestProcessRecoveryTest"
token="$(uuidgen)"
log="$(mktemp)"
trap 'rm -f "$log"' EXIT

# A process killed by the fixture may produce a nonzero adb exit status.
"${adb[@]}" shell am instrument -w -r -e class "$test_class" -e digestCrashToken "$token" -e digestCrashPhase crash "$runner" >"$log" || true
if ! grep -q 'Process crashed' "$log"; then
    cat "$log"
    exit 1
fi

"${adb[@]}" shell am instrument -w -r -e class "$test_class" -e digestCrashToken "$token" -e digestCrashPhase recover "$runner" >"$log"
cat "$log"
grep -q 'OK (1 test)' "$log"
