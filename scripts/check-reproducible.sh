#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 UltimateOsmo contributors
# SPDX-License-Identifier: MIT
#
# Builds the unsigned release APK twice, from the working tree and from a copy of HEAD in another
# directory, without the Gradle build cache, and fails unless both are identical byte for byte.
# That is what F-Droid needs to publish the APK signed with our key (reproducible builds).
#
# Usage: scripts/check-reproducible.sh [WORK_DIR]
set -euo pipefail

work=${1:-$(mktemp -d)}
mkdir -p "$work"
unset UO_KEYSTORE_FILE UO_KEYSTORE_PASSWORD UO_KEY_ALIAS UO_KEY_PASSWORD
apk_path=app/build/outputs/apk/release/app-release-unsigned.apk
build() { (cd "$1" && ./gradlew --no-build-cache --no-configuration-cache -q clean assembleRelease); }

build .
cp "$apk_path" "$work/first.apk"

rm -rf "$work/second"
mkdir -p "$work/second"
git archive HEAD | tar -x -C "$work/second"
build "$work/second"
cp "$work/second/$apk_path" "$work/second.apk"

sha256sum "$work/first.apk" "$work/second.apk"
if cmp -s "$work/first.apk" "$work/second.apk"; then
  echo "The release build is reproducible."
  exit 0
fi

echo "::error::The two release builds differ. Entries that changed:"
python3 - "$work/first.apk" "$work/second.apk" <<'PY'
import sys, zipfile
a, b = (zipfile.ZipFile(p) for p in sys.argv[1:3])
ia = {i.filename: i for i in a.infolist()}
ib = {i.filename: i for i in b.infolist()}
for name in sorted(set(ia) | set(ib)):
    x, y = ia.get(name), ib.get(name)
    if x is None or y is None:
        print(f"  only in {'second' if x is None else 'first'}: {name}")
    elif (x.CRC, x.file_size, x.date_time) != (y.CRC, y.file_size, y.date_time):
        print(f"  {name}")
PY
exit 1
