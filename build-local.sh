#!/usr/bin/env bash
set -euo pipefail
./gradlew --no-daemon testDebugUnitTest assembleDebug
printf '\nAPK: app/build/outputs/apk/debug/app-debug.apk\n'
