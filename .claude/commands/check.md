---
description: Run the quality gate - every check the project has, in order - stopping at the first failure.
---

# /check

Run each check in this order. Stop at the first non-zero exit and report it.

`scripts/check.sh` runs the same steps in one go. Until backlog issue 1 creates the commands, print
`QUALITY GATE: nothing to run yet` and stop.

1. `npm --prefix server run typecheck` - on failure print `FAILED: type check` and the errors, then stop.
2. `npm --prefix server run lint` - on failure print `FAILED: lint` and the violations, then stop.
3. `npm --prefix server run format:check` - on failure print `FAILED: format` and the files, then stop.
4. `npm --prefix server run openapi:check` - on failure print `FAILED: openapi` and the diff, then stop.
5. `npm --prefix server test` - on failure print `FAILED: server tests` with the failing test names and assertions, then stop.
6. `./gradlew -p android ktlintCheck lintDebug` - on failure print `FAILED: android lint` and the violations, then stop.
7. `./gradlew -p android testDebugUnitTest` - on failure print `FAILED: android tests` with the failing test names, then stop.

If all pass, print `QUALITY GATE: CLEAN` followed by each check's name with a ✓.
