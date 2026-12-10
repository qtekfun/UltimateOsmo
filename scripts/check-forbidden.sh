#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 UltimateOsmo contributors
# SPDX-License-Identifier: MIT
#
# Fails when a dependency or the APK carries Google Play Services, Firebase, analytics or crash
# reporting: UltimateOsmo has no internet features and must stay acceptable to F-Droid.
#
# Usage: scripts/check-forbidden.sh APK...
# Lists the release runtime dependencies with Gradle, then looks for the same packages in the dex
# code of every APK given (a library can arrive without showing up under its own group).
set -euo pipefail

groups=(
  com.google.android.gms com.google.firebase com.google.android.play com.google.mlkit
  com.google.android.datatransport com.google.android.recaptcha com.crashlytics io.fabric
  io.sentry com.bugsnag com.microsoft.appcenter com.facebook com.amplitude com.mixpanel
  com.segment com.onesignal com.huawei.hms com.appsflyer com.adjust io.branch
)

fail=0
deps=$(./gradlew -q :app:dependencies --configuration releaseRuntimeClasspath)
for g in "${groups[@]}"; do
  if grep -F -- "$g:" <<<"$deps" >/dev/null; then
    echo "::error::Forbidden dependency group $g:"
    grep -F -- "$g:" <<<"$deps" | sort -u
    fail=1
  fi
done

for apk in "$@"; do
  dex=$(unzip -Z1 "$apk" | grep -E '^classes[0-9]*\.dex$')
  for g in "${groups[@]}"; do
    descriptor="L${g//.//}/"
    for d in $dex; do
      if unzip -p "$apk" "$d" | grep -a -F -q -- "$descriptor"; then
        echo "::error::$apk ($d) contains classes from $g"
        fail=1
      fi
    done
  done
done

if [ "$fail" -eq 0 ]; then echo "No forbidden dependencies or classes found."; fi
exit "$fail"
