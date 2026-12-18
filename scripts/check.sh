#!/usr/bin/env bash
# Runs every check in order and stops at the first failure.
set -euo pipefail
cd "$(dirname "$0")/.."

step() {
  printf '\n==> %s\n' "$*"
}

step "server: install"
npm --prefix server ci

for script in typecheck lint format:check openapi:check test; do
  step "server: $script"
  npm --prefix server run "$script"
done

step "android: ktlintCheck lintDebug testDebugUnitTest assembleDebug"
./gradlew -p android ktlintCheck lintDebug testDebugUnitTest assembleDebug

# The minified release build, and no Google Play Services or Firebase in it
step "android: assembleRelease checkNoPlayServices"
./gradlew -p android assembleRelease checkNoPlayServices

printf '\nAll checks passed.\n'
