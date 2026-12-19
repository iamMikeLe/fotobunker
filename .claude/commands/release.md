---
description: Draft release notes for everything merged since the last release, propose the version, then open the release PR and publish the GitHub release after my merge. Stops for approval at each step.
argument-hint: [version] (empty: proposed from the changes)
---

# /release

Version: $ARGUMENTS (empty: propose one).

Release scheme: semver, tags `vX.Y.Z`. The version lives in `server/package.json` and `server/package-lock.json` (bumped together with
`npm --prefix server version <new> --no-git-tag-version`). The Android version is not edited: the build
takes `versionName` and `versionCode` from the tag. Breaking changes only on a
major version.
Notes are written for: people who self-host Fotobunker and use the app, in English.

## 1. What would ship

1. `git fetch --tags origin`. The last release is the newest tag on `main`
   (`git describe --tags --abbrev=0 origin/main`). No tag yet: say so and ask from where
   the first release counts.
2. The merged PRs since then: `git log --first-parent --format='%H %s' <tag>..origin/develop`,
   then `gh pr view <number> --json number,title,body,labels,closingIssuesReferences,url` for each.
   A commit that isn't a PR is listed as it is.
3. Check out `origin/develop` in a temporary worktree and run `scripts/check.sh`. If it
   fails, stop and show the failure: nothing ships on a red check. Remove the worktree after.

## 2. Draft the notes

Group each PR by its title's type and its linked issues' labels:

| Section | From |
|---|---|
| Before you update | breaking changes and migration notes from the PR bodies |
| Security | `SEC-` issues, the `security` label |
| New | `feat` |
| Fixed | `fix`, `FIX-` issues, the `bug` label |
| Improved | user-visible `perf` or `refactor` changes |
| Under the hood | `chore`, `ci`, `docs`, `test`, `build`, `REF-` and `TEST-` issues: one line with the count, the PRs listed in a `<details>` block |

- One line per change, written for the audience above: what they can do now, or what no longer goes
  wrong. No file or function names. End each line with the PR link (`#12`).
- Several PRs for one feature become one line.
- On a public repository, a security line says what was fixed in general terms, never how to exploit it.
- Leave out empty sections. A PR you can't place goes into a "To check" list for me.

Propose the version: with semver, a breaking change raises the major (the minor before 1.0), a `feat`
the minor, anything else the patch. With date tags, today's date.

Show the version, the notes and the "To check" list. Wait for `ok` or my edits.

## 3. Release PR

On `ok`:

1. On a branch `chore/release-<version>` from `develop`, bump `server/package.json` and `server/package-lock.json`, commit it in the repo's commit format, push, and open a PR against
   `develop`. In the same commit, `CHANGELOG.md` moves the `## [Unreleased]` entries under
   `## [X.Y.Z] - YYYY-MM-DD` (the approved notes) and starts an empty `## [Unreleased]`; the release
   workflows publish that section. Wait for `Bumped` (my merge), then pull.
2. Open a PR from `develop` to `main` titled `Release <version>`, with the notes
   as its body. Its last line says: merge with a merge commit, not a squash, so the two branches
   don't diverge.
3. Reply with the PR link and wait for `Released`.

## 4. Publish

On `Released`:

1. Check the PR is merged (`gh pr view <number> --json state,mergeCommit`). If not, say so and stop.
2. Write the notes to a scratchpad file with `scripts/release-notes.sh <tag> > <file>`; if that fails
   (no section for the tag), stop and say so. Then
   `gh release create <tag> --target main --title "<tag>" --notes-file <file>`, with the tag from the
   scheme (`v<version>`, also the title). The tag starts the image and APK workflows (see
   `docs/releasing.md`).
3. Reply with the release URL.

## What you do not do

- You don't merge, and you don't push to `main` or `develop`.
- You don't publish notes I haven't approved, or a release whose PR isn't merged.
- You don't rewrite or delete existing tags or releases.
