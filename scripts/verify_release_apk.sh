#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 && $# -ne 3 ]]; then
    echo "Usage: bash scripts/verify_release_apk.sh AAPT2 RELEASE_APK [SIGNER_SHA256]" >&2
    exit 2
fi

aapt2=$1
apk=$2
if [[ $# -eq 3 ]]; then
    source "$(dirname "${BASH_SOURCE[0]}")/apk_signing.sh"
    verify_apk_signer "$(dirname "$aapt2")/apksigner" "$apk" "$3"
fi

permissions=$("$aapt2" dump permissions "$apk")
for permission in android.permission.INTERNET android.permission.POST_NOTIFICATIONS; do
    if grep -Fq "name='$permission'" <<< "$permissions"; then
        echo "Release APK declares $permission" >&2
        exit 1
    fi
done

manifest=$("$aapt2" dump xmltree "$apk" --file AndroidManifest.xml)
android_namespace='http://schemas\.android\.com/apk/res/android'
if grep -Eq "A: ${android_namespace}:debuggable\(0x[[:xdigit:]]+\)=true$" <<< "$manifest"; then
    echo "Release APK is debuggable" >&2
    exit 1
fi

for component in SpikeActivity SpikeNotificationListener DigestClockChangeReceiver; do
    if grep -Eq "A: ${android_namespace}:name\(0x[[:xdigit:]]+\)=\"([^\"]*\.)?${component}\"" <<< "$manifest"; then
        echo "Release APK declares debug component $component" >&2
        exit 1
    fi
done

if ! grep -Eq "A: ${android_namespace}:allowBackup\(0x[[:xdigit:]]+\)=false$" <<< "$manifest"; then
    echo "Release APK must explicitly disable application backup" >&2
    exit 1
fi
if grep -Eq "A: ${android_namespace}:backupAgent\(" <<< "$manifest"; then
    echo "Release APK must not declare a custom backup agent" >&2
    exit 1
fi

# Production holding requires a generation-safe Android dismissal path.
bash "$(dirname "${BASH_SOURCE[0]}")/verify_no_listener_dismissal.sh" "$(dirname "$aapt2")/dexdump" "$apk"

resources=$("$aapt2" dump resources "$apk")

verify_backup_rules() {
    local resource_file=$1 root=$2 sections=$3 xml
    xml=$("$aapt2" dump xmltree "$apk" --file "$resource_file")
    awk -v root="$root" -v sections="$sections" '
        function record_exclusion() {
            if (exclusion && whole_domain && scope != "") excluded[scope, domain] = 1
            exclusion = whole_domain = 0
            domain = ""
        }
        $1 == "E:" {
            record_exclusion()
            depth = match($0, /[^ ]/) - 1
            if (depth == 0) {
                actual_root = $2
                scope = ($2 == "full-backup-content" ? $2 : "")
            } else if (root == "data-extraction-rules" && depth == 4 &&
                       ($2 == "cloud-backup" || $2 == "device-transfer")) {
                scope = $2
            } else if ($2 == "exclude" && scope != "" &&
                       depth == (root == "full-backup-content" ? 4 : 8)) {
                exclusion = 1
            } else {
                unexpected_element = 1
            }
        }
        $1 == "A:" && exclusion {
            if ($2 ~ /^domain="/) {
                domain = $2
                sub(/^domain="/, "", domain)
                sub(/"$/, "", domain)
            }
            if ($2 == "path=\".\"") whole_domain = 1
        }
        END {
            record_exclusion()
            if (actual_root != root || unexpected_element) {
                print "Expected " root " rules with exclusions only in the supported sections"
                exit 1
            }
            section_count = split(sections, section_names, " ")
            domain_count = split("root file database sharedpref external device_root device_file device_database device_sharedpref", domains, " ")
            for (i = 1; i <= section_count; i++) {
                for (j = 1; j <= domain_count; j++) {
                    if (!excluded[section_names[i], domains[j]]) {
                        print section_names[i] " must exclude the entire " domains[j] " domain"
                        invalid = 1
                    }
                }
            }
            exit invalid
        }
    ' <<< "$xml" >&2
}

for backup_attribute in fullBackupContent dataExtractionRules; do
    case "$backup_attribute" in
        fullBackupContent)
            expected_resource=legacy_backup_exclusions
            root=full-backup-content
            sections=full-backup-content
            ;;
        dataExtractionRules)
            expected_resource=backup_exclusions
            root=data-extraction-rules
            sections="cloud-backup device-transfer"
            ;;
    esac
    resource_id=$(awk -v name="xml/$expected_resource" '$1 == "resource" && $3 == name { print $2 }' <<< "$resources")
    if [[ -z "$resource_id" ]] ||
        ! grep -Eq "A: ${android_namespace}:${backup_attribute}\(0x[[:xdigit:]]+\)=@${resource_id}$" <<< "$manifest"; then
        echo "Release APK must link $backup_attribute to xml/$expected_resource" >&2
        exit 1
    fi
    resource_file=$(awk -v name="xml/$expected_resource" '
        $1 == "resource" { match_resource = ($3 == name) }
        match_resource && $2 == "(file)" { print $3 }
    ' <<< "$resources")
    if [[ -z "$resource_file" ]]; then
        echo "Release APK must package xml/$expected_resource" >&2
        exit 1
    fi
    verify_backup_rules "$resource_file" "$root" "$sections"
done

"$(dirname "$aapt2")/zipalign" -c -P 16 4 "$apk" || {
    echo "Release APK failed 16 KB ZIP alignment checks" >&2
    exit 1
}

python3 "$(dirname "${BASH_SOURCE[0]}")/verify_elf_alignment.py" "$apk"

bytes=$(wc -c < "$apk")
bytes=${bytes//[[:space:]]/}
if (( bytes >= 10000000 )); then
    echo "Release APK is $bytes bytes and exceeds the under-10-MB budget" >&2
    exit 1
fi

echo "Release APK passed permission, debug component, backup rules, 16 KB ZIP and ELF alignment, and size checks ($bytes bytes)"
