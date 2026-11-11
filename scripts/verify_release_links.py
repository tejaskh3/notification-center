"""Compare the packaged public links with the release's approved URLs."""

import argparse
import re
import subprocess
import sys
from urllib.parse import urlsplit

RESOURCE_HEADER = re.compile(r"^    resource 0x[0-9a-f]+ string/(\w+)$")
RESOURCE_VALUE = re.compile(r"^      \(([^)]*)\) (.+)$")


def verify_links(aapt2, apk, expected):
    for name, url in expected.items():
        try:
            parsed = urlsplit(url)
            valid = (
                parsed.scheme == "https"
                and parsed.hostname
                and parsed.username is None
                and not any(character.isspace() for character in url)
            )
        except ValueError:
            valid = False
        if not valid:
            raise ValueError(f"Expected an HTTPS URL without credentials for {name}")

    dump = subprocess.check_output([aapt2, "dump", "resources", apk], text=True)
    values = {name: [] for name in expected}
    name = None
    for line in dump.splitlines():
        if line.startswith("    resource ") or line.startswith("  type "):
            header = RESOURCE_HEADER.fullmatch(line)
            name = header[1] if header else None
        elif name in values:
            value = RESOURCE_VALUE.fullmatch(line)
            if value:
                values[name].append((value[1], value[2]))

    for name, url in expected.items():
        if not any(configuration == "" for configuration, _ in values[name]):
            raise ValueError(f"Missing default string resource {name}")
        if any(value != f'"{url}"' for _, value in values[name]):
            raise ValueError(f"Packaged string resource {name} differs from the expected URL")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("aapt2", help="path to Android SDK aapt2")
    parser.add_argument("apk", help="standalone APK or base APK from a delivered split set")
    parser.add_argument("privacy_policy_url")
    parser.add_argument("weekly_download_url")
    args = parser.parse_args()
    try:
        verify_links(
            args.aapt2,
            args.apk,
            {
                "privacy_policy_url": args.privacy_policy_url,
                "weekly_share_download_url": args.weekly_download_url,
            },
        )
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        print(error, file=sys.stderr)
        return 1
    print("Packaged privacy policy and weekly download URLs match")
    return 0


if __name__ == "__main__":
    sys.exit(main())
