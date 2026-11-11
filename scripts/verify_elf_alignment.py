"""Verify 16 KiB load segment alignment for native libraries packaged in an APK."""

import argparse
import struct
import sys
import zipfile

PAGE_SIZE = 16 * 1024
PT_LOAD = 1


def check_library(data):
    if data[:4] != b"\x7fELF" or len(data) < 16 or data[5] != 1:
        raise ValueError("expected little-endian ELF")

    elf_class = data[4]
    if elf_class == 1:
        header = struct.Struct("<16sHHIIIIIHHHHHH")
        segment = struct.Struct("<IIIIIIII")
    elif elf_class == 2:
        header = struct.Struct("<16sHHIQQQIHHHHHH")
        segment = struct.Struct("<IIQQQQQQ")
    else:
        raise ValueError("unknown ELF class")

    fields = header.unpack_from(data)
    table_offset, entry_size, entry_count = fields[5], fields[9], fields[10]
    if table_offset < header.size or entry_size != segment.size or table_offset + entry_count * entry_size > len(data):
        raise ValueError("invalid program header table")

    has_load_segment = False
    for index in range(entry_count):
        fields = segment.unpack_from(data, table_offset + index * entry_size)
        if fields[0] != PT_LOAD:
            continue
        has_load_segment = True
        offset, address = fields[1:3] if elf_class == 1 else fields[2:4]
        alignment = fields[-1]
        if alignment < PAGE_SIZE or alignment & (alignment - 1):
            raise ValueError(f"LOAD segment {index} has alignment {alignment:#x}, expected at least {PAGE_SIZE:#x}")
        if (address - offset) % PAGE_SIZE:
            raise ValueError(f"LOAD segment {index} has incongruent file and virtual offsets")

    if not has_load_segment:
        raise ValueError("no LOAD segments")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk")
    args = parser.parse_args()

    with zipfile.ZipFile(args.apk) as apk:
        libraries = [
            entry for entry in apk.infolist()
            if entry.filename.startswith("lib/") and entry.filename.endswith(".so")
        ]
        for entry in libraries:
            try:
                check_library(apk.read(entry))
            except (ValueError, struct.error) as error:
                print(f"{entry.filename}: {error}", file=sys.stderr)
                return 1
        print(f"Verified 16 KB ELF LOAD alignment in {len(libraries)} native libraries")
        return 0


if __name__ == "__main__":
    sys.exit(main())
