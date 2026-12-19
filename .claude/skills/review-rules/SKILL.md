---
name: review-rules
description: The project's code review rules. Checks a diff rule by rule and ends with REVIEW_RESULT CLEAN or ISSUES_FOUND. Used by the task-reviewer agent; also use when asked to "review my changes".
---

# Review rules

Check every rule against the changed code only. Report real violations in the diff, with file and
line. No general advice.

## Architecture

- **`arch.public-repo`** - The diff adds no secrets, `.env` files, keystores, real domains or server
  addresses, links to private tools or documents, personal data or real media (approved Git LFS
  samples excepted). Examples use `example.com` and made-up names.
- **`arch.contract-from-server`** - An API change edits the TypeBox schema, and the regenerated
  `openapi/api.yaml` is committed in the same PR. A hand edit to `openapi/api.yaml` is a violation.
- **`arch.validate-input`** - Request data is validated by its TypeBox schema before use. Casting it
  into shape is a violation.
- **`arch.no-server-transcoding`** - Server code doesn't re-encode uploaded media; it only makes
  thumbnails and poster frames.
- **`arch.authenticated-files`** - A route that serves or changes media checks the session and that the
  user owns the item. No library file is served as a public static file.
- **`arch.server-built-paths`** - Paths on disk are built from ids and dates, never from a file name
  or path the client sends.
- **`arch.no-signup`** - No route creates users except the admin user routes and first-run setup.
- **`arch.no-play-services`** - No Google Play Services or Firebase dependency in `android/`.
- **`arch.migrations-both-databases`** - A schema change adds a migration that runs on SQLite and
  Postgres. An already merged migration file is never edited.
- **`arch.only-smaller`** - Optimiser code keeps the rule that the original is uploaded unchanged when
  the result isn't smaller.

## Code quality

- **`code.no-suppressions`** - No new type-checker or linter suppression without a one-line reason.
- **`code.file-size`** - No changed source file is over 300 lines of code (test and style files are exempt; blank
  lines, comments and imports don't count; `node .claude/hooks/code-lines.mjs <file>`) unless its first line has a
  `large-file: <reason>` comment and the PR repeats the reason. A reason that doesn't hold up (vague,
  like "todo" or "big file", or the file has separable responsibilities) is a violation.
- **`code.full-names`** - New names are spelled out. Common terms (`id`, `url`) and short-lived
  locals (`e`, `i`) are fine.
- **`code.no-dumping-ground`** - No new `utils` / `helpers` file unless it groups related helpers used
  in two or more places.
- **`code.no-dead-code`** - No commented-out code, unused exports or leftover debug logging.
- **`code.scope`** - Nothing beyond the issue: no extra features, options or unrelated refactors.

## Tests

- **`test.new-code-tested`** - New source files with logic have a test where `CLAUDE.md` puts it (next to the file, in `server/test/` or under Android's `src/test/`) covering the main
  path and one edge or failure case. Barrel files and type-only files are exempt.
- **`test.behaviour`** - Tests go through the public interface, not implementation details.
- **`test.existing-not-broken`** - The change doesn't quietly invalidate existing tests (a removed test
  id, a renamed label an assertion checks, a schema a fixture no longer fits).
- **`test.not-weakened`** - No test is deleted, skipped or loosened to make it pass.

## TypeScript (server)

- **`ts.no-any`** - No `any`. Use `unknown`, a generic or a real type.
- **`ts.no-casts`** - No `as` casts. `as unknown as X` in production code is always a violation.
  Allowed: `as const`; a narrowing the compiler can't follow, with a one-line comment; a partial mock
  cast in a test file. `@ts-ignore` and `@ts-expect-error` need a one-line reason.
- **`ts.unchecked-index`** - With `noUncheckedIndexedAccess`, an indexed read is used only after a
  guard. (Skip if the project doesn't enable it.)
- **`ts.named-exports`** - No default exports, except config files.

## Kotlin (Android)

- **`kotlin.no-bang-bang`** - No `!!` without a one-line reason.
- **`kotlin.structured-concurrency`** - No `GlobalScope`; coroutines run in `viewModelScope`, a
  lifecycle scope or WorkManager.
- **`compose.state-hoisting`** - Composable screens take state and callbacks; ViewModels hold the
  state, and composables don't call repositories or the API directly.
- **`compose.theme-tokens`** - Colours, fonts and radii come from the app theme, not literals in a
  screen.

## Output

One line per rule, in the order above:

- `[PASS] rule-id`
- `[FAIL] rule-id - path/to/file:42 what is wrong and what to do instead`
- `[SKIP] rule-id - reason` (only when the diff has no code this rule applies to)

Every rule gets a line. Then exactly one final line:

- `REVIEW_RESULT: CLEAN` when there is no `[FAIL]`
- `REVIEW_RESULT: ISSUES_FOUND` otherwise
