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

step "android: ktlintCheck :buildSrc:ktlintCheck (app and buildSrc), lintDebug, testDebugUnitTest, buildSrc tests, assembleDebug, assembleRelease, checkNoPlayServices"
./gradlew -p android ktlintCheck :buildSrc:ktlintCheck lintDebug testDebugUnitTest :buildSrc:test assembleDebug assembleRelease checkNoPlayServices

printf '\nAll checks passed.\n'
