# Shared by standalone and split APK verification.
verify_apk_signer() {
    local apksigner=$1 apk=$2 expected_signer certificate_report actual_signer
    expected_signer=$(printf '%s' "$3" | tr -d ':' | tr '[:upper:]' '[:lower:]')
    if [[ ! "$expected_signer" =~ ^[[:xdigit:]]{64}$ ]]; then
        echo "Expected a SHA-256 signing certificate fingerprint" >&2
        return 2
    fi

    certificate_report=$("$apksigner" verify --print-certs "$apk")
    actual_signer=$(awk '/^Signer #[0-9]+ certificate SHA-256 digest: / { print $NF }' <<< "$certificate_report")
    if [[ "$actual_signer" != "$expected_signer" ]]; then
        echo "Release APK signing certificate does not match the expected SHA-256 fingerprint" >&2
        return 1
    fi
    echo "Release APK signature and signing certificate verified"
}
