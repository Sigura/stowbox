#!/usr/bin/env bash
# The project's one check command, fastest first.
set -euo pipefail
cd "$(dirname "$0")/.."

[[ -x ./gradlew ]] || { echo "gradlew missing or not executable" >&2; exit 1; }

echo "== :core tests"
./gradlew :core:test --console=plain -q
echo "== :app Kotlin compile"
./gradlew :app:compileDebugKotlin --console=plain -q
echo "== :app unit tests"
./gradlew :app:testDebugUnitTest --console=plain -q
if [[ "${1:-}" == "--apk" ]]; then
    echo "== assembleDebug"
    ./gradlew :app:assembleDebug --console=plain -q
    echo "APK: app/build/outputs/apk/debug/app-debug.apk"
fi
echo "All checks passed"
