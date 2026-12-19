# Releasing

How a release is cut and what the workflows do. Only the maintainer does this.

## One-time setup

### The signing keystore

The Android app is signed with a key you keep. Lose it and existing installs can no longer be updated,
so back it up somewhere safe and private (never in this repository).

```sh
keytool -genkeypair -v -keystore fotobunker-release.jks -alias fotobunker \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -i fotobunker-release.jks | tr -d '\n' > keystore.base64.txt
```

Under Settings, Secrets and variables, Actions of the GitHub repository, create four secrets:

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | the contents of `keystore.base64.txt` |
| `ANDROID_KEYSTORE_PASSWORD` | the keystore password |
| `ANDROID_KEY_ALIAS` | `fotobunker` (the alias you gave) |
| `ANDROID_KEY_PASSWORD` | the key password |

Then delete `keystore.base64.txt`. A tag build fails with a clear message when a secret is missing.

### The image registry

The server image is published to `ghcr.io/<repository owner, lowercase>/fotobunker-server` with the
workflow's own token; nothing to create. After the first push, open the package's page on GitHub and set
its visibility to public so people can pull it without signing in.

## Cutting a release

1. Run `/release`. It drafts the notes, bumps the server version in `server/package.json` (the Android version comes from the tag), moves `CHANGELOG.md`'s Unreleased entries
   under `## [X.Y.Z] - date` and opens the release PR.
2. Merge the release PR to `main` with a merge commit, then say `Released`. `/release` creates the tag
   `vX.Y.Z` and the GitHub release from that changelog section.
3. The tag starts the two workflows below. Check both ran green under Actions.

To try the pipeline first, tag a pre-release such as `v0.1.0-rc.1`. It needs its own
`## [0.1.0-rc.1]` section in `CHANGELOG.md`. It publishes the image tags `0.1.0-rc.1` and a `sha-<commit>`
tag, but not `latest`, and the release is marked as a pre-release.

## What the workflows do

`release images` (`.github/workflows/release-images.yml`)
- Builds the server image for amd64 and arm64 separately, runs the native-module, ffmpeg and ffprobe
  checks on each (arm64 under QEMU) and scans each with Trivy. The run fails on a HIGH or CRITICAL
  vulnerability that has a fix. Nothing is pushed before both scans pass.
- A second job, on tags only, pushes the image by digest with no tag (provenance and an SBOM included),
  reusing the layers that were scanned. It then runs the same checks and the Trivy scan on both platforms
  of the pushed digest. Only when they pass does it add the tags `1.2.3`, `1.2`, `sha-<commit>` and, for a
  full release only, `latest`. The image name is always the repository owner in lowercase.
- If a check fails after the push, an untagged digest stays in GHCR and nothing a user pulls changed.
  Delete it under the repository's Packages page (Package settings, or Manage versions, delete the
  untagged version), fix the cause and tag again.
- The image size is in the run summary. The static ffmpeg and the `node` base image are pinned
  by digest in `server/Dockerfile`. Trivy cannot see inside the static ffmpeg, and the pins do not move
  on their own: bump both by hand now and then.
- Pull requests that change the image, and manual runs, build and scan only.

`release apk` (`.github/workflows/release-apk.yml`)
- Builds `assembleRelease` with the version from the tag, signs it with the keystore secrets, checks the
  signature with `apksigner`, and a second job attaches `fotobunker-<tag>.apk` to the GitHub release
  with the tag's section of `CHANGELOG.md` (`scripts/release-notes.sh <tag>`) as its body. A tag
  without a section fails.
- The signing secrets are only used on tag builds. Pull requests and manual runs build an unsigned APK
  and publish nothing.

Local builds are never signed: the signing settings are read from the environment only when
`ANDROID_KEYSTORE_FILE` is set.
