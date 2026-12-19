# Fotobunker

A self-hosted photo and video library. The Android app (Kotlin, Jetpack Compose, Media3) shrinks photos
and videos on the phone and uploads them to a TypeScript server (Node 24, Fastify, SQLite or Postgres)
that each person runs in Docker. Decisions and their reasons are in `docs/decisions.md`; the stack and
architecture in `docs/technical-plan.md`; the version 1 task list in `docs/backlog.md`.

## Commands

- `npm --prefix server ci` - install the server's dependencies (npm, Node 24)
- `npm --prefix server run dev` - run the server locally on `127.0.0.1:3000` against a temporary data
  folder (removed on exit, so data is lost at each restart); sign in as `admin` with the password
  `development-password`, an account that exists only in that temporary folder. Anything you set in the
  environment (`PORT`, `HOST`, `PUBLIC_URL`) wins. To keep data, set your own `DATA_DIR` or
  `DATABASE_URL` together with your own `ADMIN_USERNAME` and `ADMIN_PASSWORD` for the first start
- `npm --prefix server run openapi:generate` - regenerate `openapi/api.yaml` from the TypeBox schemas
- Server checks: `npm --prefix server run typecheck`, `run lint`, `run format:check`, `run openapi:check`
  (regenerates the spec and fails if `openapi/api.yaml` differs), `test`
- `npm --prefix server run seed` (through `scripts/seed.sh`) - fill a running dev server with demo data
- Android: open `android/` in Android Studio, or `./gradlew -p android assembleDebug`; checks:
  `./gradlew -p android ktlintCheck lintDebug testDebugUnitTest`
- `scripts/check.sh` - every server and Android check in order (the Android step also runs the buildSrc
  checks, `assembleDebug`, `assembleRelease` and `checkNoPlayServices`); must pass before a PR. The
  `/check` command runs it and reports the first failure

## Structure

```text
server/     Fastify server: src/<module>/ (api, auth, users, uploads, media, albums, presets, processing,
            settings, storage, streaming, health, database, config), scripts/ (dev, seed, openapi),
            test/ for integration tests, Dockerfile
android/    Android app: app/src/main/kotlin/app/fotobunker/<feature>/ (signin, session, library, viewer,
            albums, trash, upload, optimise, settings, admin, navigation, theme, database, api); the
            API client is generated into build/
openapi/    api.yaml, generated from the server's TypeBox schemas and committed; never edited by hand
docs/       decisions, technical plan, backlog, design sketch and theme tokens, and the self-host docs
            (install, configuration, backups, optimisation, architecture, seed, releasing)
scripts/    development helpers (check.sh, seed.sh, release-notes.sh, make-samples.sh)
.github/    CI workflows, issue and PR templates
```

## Conventions

- Spell names out (`navigation`, not `nav`); common terms like `id`, `url` and short-lived locals are fine.
- No `utils` / `helpers` dumping grounds. A helper with one caller lives in the file that uses it.
- Use the type system the language offers; don't silence the type checker or linter without a
  one-line reason.
- Build cross-layer changes in this order: database migration, TypeBox schema and route, regenerated
  `openapi/api.yaml`, then the Android code that uses it.
- Examples to match: the server module `server/src/albums/` (routes, TypeBox schemas, a store with a
  SQLite and a Postgres version, tests in `server/test/`) and the Android feature
  `android/app/src/main/kotlin/app/fotobunker/albums/` (screen, ViewModel, repository, Hilt module,
  tests under `src/test/`).
- Product rules from `docs/decisions.md` and `docs/technical-plan.md`:
  - Transcoding happens only on the phone. The server makes thumbnails and poster frames only.
  - Files are only ever made smaller. If the result is not smaller than the original, the original is
    uploaded unchanged.
  - There is no sign-up. Only the admin creates users.
  - Every file is served through an authenticated route that checks the owner; nothing in the library
    is a public static file.
  - Paths on disk are built by the server from ids and dates, never from file names the client sends.
  - No Google Play Services in the Android app.
  - `openapi/api.yaml` is generated from the TypeBox schemas; a CI check fails when it is out of date.
  - No Redis and no machine learning in version 1. The release build requires HTTPS.

**Server (TypeScript)**

- Named exports only (config files excepted).
- Strict TypeScript with `noUncheckedIndexedAccess`: no `any`, no `as` casts except `as const` (partial
  mocks in tests excepted), no `@ts-ignore` / `@ts-expect-error` without a one-line reason.
- Request and response shapes are TypeBox schemas; Fastify validates them.

**Android (Kotlin)**

- No `!!` without a one-line reason. No `GlobalScope`: use `viewModelScope`, or WorkManager for work that
  must outlive the screen.
- Screens take state and callbacks; ViewModels hold the state. Dependencies come through Hilt.
- Colours, fonts and radii come from the Compose theme that mirrors `docs/design/theme.css` (light,
  dark, sand); the viewer is always dark. Never hard-code them in a screen.

## Public repository

This repository is public. Anything committed, and anything in an issue, PR or comment, is published.

- Never commit secrets, `.env` files, keystores, real domains or server addresses, links to private
  tools or documents (claude.ai artifacts, private repos), personal data, or real photos and videos.
  The approved Git LFS sample files are the exception.
- The maintainer's own domain, `.env` and data live in the private deployment repo, never here.
- Examples use `example.com`, `localhost` and made-up names.
- Security findings are reported privately to the maintainer, never in public issues, PRs or commit
  messages.
- If unsure whether something is sensitive, ask before committing it.

## Branches and commits

- Never commit or push to `main`. All work goes through PRs against `develop`.
- Branch, commit and PR title formats: `.claude/templates/git/`.
- Never force-push, never skip hooks, never amend a pushed commit.

## Workflow

- One task, one branch in its own worktree, one PR.
- Read the closest existing example of what you're adding before writing it, and match its shape.
- Ask about blocking questions instead of guessing. Only an explicit approval starts the work.
- Releases run through `/release`: notes for the people using the product, a release PR, then the
  GitHub release after my merge.
- Merging is always mine. Nothing is ever pushed to `main` or `develop` directly.
- Report real results. Never say a check passed unless you ran it and saw it pass.
- Running the app: point it at temporary data, never the repo's real data files, and stop every
  process you started before you report. Never stop a process you didn't start.
- Single tasks run through `/work-on`: structural changes get a plan from the `architect` agent;
  the `implementer` builds; the `task-reviewer` reviews with `review-rules`, at most 3 rounds.
  Commit, push and PR only after my reply at each checkpoint.
- Small, local changes (1-3 files, nothing structural) run through `/quick-fix`: one `implementer` in a
  worktree, a diff review by the main session with `review-rules`, then the same commit checkpoint.
  Features, structural changes and unclear tasks use `/work-on`; several independent tasks use waves.
- `/audit` scans the codebase and drafts verified `SEC-`, `FIX-`, `REF-`, `DOC-` and `TEST-` issues.
- Sprints run through `/backlog` (or `/audit`), `/plan-waves` and `/deliver`: one `wave-implementer` per issue,
  reviewed by the `wave-reviewer` with `review-rules`, at most 2 rounds. Wave-implementers commit, push
  their own task branch and open draft PRs without asking; comments on issues and PRs follow
  `/deliver`.

## Tests

- Server unit tests sit next to the file they test (`foo.ts` -> `foo.test.ts`); server integration tests
  live in `server/test/`. Android unit tests are `src/test/.../FooTest.kt`, instrumented tests
  `src/androidTest/.../FooTest.kt`.
- New logic gets a test for the main path and at least one edge or failure case.
- Test behaviour through the public interface, not implementation details.
- Layers (default; setup-claude adapts them to the repo's tools):
  - unit: pure logic only (Vitest on the server: paths, presets, token rotation, quotas; JUnit on
    Android: preset maths, queue state machine);
  - integration: Room DAO tests, and repositories against MockWebServer;
  - server: endpoints through Fastify `inject` against a temporary SQLite file and a temporary data
    folder, never real files or databases;
  - end-to-end: a tus upload, list, fetch and delete against the Docker image, and Compose UI tests on
    the emulator, each added as its own task, not in every PR;
  - on device: hardware HEVC encoding, 10-bit HDR, Ultra HDR gain maps, EXIF and background uploads are
    checked on the real phone (instrumented tests on the S24), not the emulator.
- Test media comes from the shared sample set in Git LFS, never from personal files.
- Per feature: one test for the main success case and one for failure or an edge case. No snapshots,
  no tests of internal calls, no coverage targets.
- Never weaken, skip or delete a test to make it pass.

## Size

- The smallest change that fully solves the issue. No refactors outside it; list them as follow-ups.
- Line counts mean lines of code: blank lines, comments (JSDoc included) and imports don't count, and text
  files (Markdown, JSON, lock files) aren't code. `node .claude/hooks/code-lines.mjs <file>` counts them.
- Aim for files around 100-150 lines of code.
- No source file over 300 lines of code. Split it by responsibility. If there's a good reason to keep
  it whole (a list, a generated table), put a `large-file: <reason>` comment on its first line, in the
  file's comment syntax, and repeat the reason in the PR. The reason says why this file can't be
  split; "todo" or "big file" isn't one. A hook blocks commits and PRs that break this, including a
  reason under three words. Test files (and files under test folders) and style files (CSS, SCSS)
  are exempt: they can grow past 300 lines, though splitting a long test file by the behaviour it
  covers still helps.

## Writing

- Docs, comments and PR text are short, plain and written for the team working on this product.
- Write about the product, not about how the work was organised.
