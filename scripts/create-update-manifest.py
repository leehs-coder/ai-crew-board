#!/usr/bin/env python3
"""Create the Android updater manifest from the signed APK's actual metadata."""
import argparse
import hashlib
import json
import pathlib
import re
import subprocess


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", required=True, type=pathlib.Path)
    parser.add_argument("--aapt", required=True, type=pathlib.Path)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--output", required=True, type=pathlib.Path)
    args = parser.parse_args()
    badging = subprocess.run([str(args.aapt), "dump", "badging", str(args.apk)],
                             text=True, check=True, capture_output=True).stdout
    match = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",
                      badging, re.MULTILINE)
    if not match:
        raise SystemExit("Cannot read APK package version")
    package, code, version = match.groups()
    if package != "com.example.aitaskwidget" or not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", args.tag):
        raise SystemExit("Unexpected package name or release tag")
    if args.tag != f"v{version}" or not 0 < int(code) <= 2147483647:
        raise SystemExit("Tag must match the APK versionName; versionCode must be positive")
    size = args.apk.stat().st_size
    if args.apk.name != "ai-crew-board.apk" or not 0 < size <= 100 * 1024 * 1024:
        raise SystemExit("Unexpected APK name or size")
    with args.apk.open("rb") as source:
        sha = hashlib.file_digest(source, "sha256").hexdigest()
    data = {"packageName": package, "versionCode": int(code), "versionName": version,
            "apk": args.apk.name, "bytes": size, "sha256": sha}
    args.output.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
