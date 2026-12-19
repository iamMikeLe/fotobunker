---
description: Run the quality gate - every check the project has, in order - stopping at the first failure.
---

# /check

Run `scripts/check.sh`. It installs the server's dependencies, then runs the server checks (type check,
lint, format, openapi, tests) and the Android checks (ktlint, lint, unit tests, builds, Play Services
check) in order, and stops at the first failure. Gradle needs `JAVA_HOME` (JDK 21) and `ANDROID_HOME`.

- Exit code 0: print `QUALITY GATE: CLEAN` and the last lines of its output.
- Non-zero: find the last `==> <step>` line before the failure, print `FAILED: <step>` with the
  errors, failing test names or violations from the output, and stop. Don't run later steps by hand.
