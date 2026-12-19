# Contributing

## Setup

- Node 24 (`.nvmrc`), then `npm --prefix server ci`. `npm --prefix server run dev` starts a server on
  `127.0.0.1:3000` with temporary data; sign in as `admin` with the password `development-password`
  (only in the temporary folder; with your own `DATA_DIR` or `DATABASE_URL`, set `ADMIN_USERNAME` and
  `ADMIN_PASSWORD` yourself).
- JDK 21 and the Android SDK (platform 37.2) for the app. Open `android/` in Android Studio, or use
  `./gradlew -p android assembleDebug` (set `ANDROID_HOME` or add a `local.properties`, which is not
  committed).

## Checks

`scripts/check.sh` runs every server and Android check in order and stops at the first failure. It
must pass before you open a PR; CI runs the same script in a job named `check`.

## Branches, commits and PRs

- Work on a branch off `develop`: `<type>/<issue-id>-<short-description>`, for example
  `feat/fb-10-tus-uploads`.
- Commit messages and PR titles: `<type>: <description> [FB-<number>]`, with type `feat`, `fix`,
  `docs`, `chore`, `ci`, `perf`, `refactor`, `test` or `build`.
- Open the PR against `develop`. Keep it small and about one issue. Never push to `main` or `develop`.
- New logic gets a test for the main path and one for an edge or failure case.
- No source file over 300 lines of code; split it by responsibility.

## This repository is public

Never commit secrets, `.env` files, keystores, real domains or server addresses, personal data, or real
photos and videos. Examples use `example.com`, `localhost` and made-up names. Report security problems
privately to the maintainer, not in issues or PRs.
