# Decisions and context

What Fotobunker is for, what has been decided and why, and what is still open. Read this first; the
[technical plan](technical-plan.md) and the [backlog](backlog.md) build on it.

## Why it exists

The goal is a personal "own cloud" for photos and videos you want to watch now and then without
keeping them on the phone. The app shrinks every photo and video to phone-screen quality before
upload, which saves space on the phone and on the server.

- Originals are kept somewhere else (another backup). Fotobunker stores the phone-quality copies only.
- Quality must not visibly drop on a Galaxy S24 Ultra screen. Bigger screens may look softer; that is
  accepted.
- There is no sign-up. Only the admin creates users.
- Android only. No iPhone app, no web viewer in version 1.

## Quality target and presets

The target screen is the Galaxy S24 Ultra: 3120 × 1440 at its highest setting, 2340 × 1080 as shipped.
Balanced is the default preset.

| Preset | Photos | HDR photos | Videos | Note |
| --- | --- | --- | --- | --- |
| Space saver | 2560 px long side, WebP 85 | Ultra HDR JPEG 85 | 1080p HEVC, 6–8 Mbps | Sharp at the default 2340 × 1080 setting |
| Balanced (default) | 4000 px long side, WebP 90 | Ultra HDR JPEG 90 | 1440p (2560 × 1440) HEVC, 12 Mbps at 30 fps, 18 Mbps at 60 fps | Matches a 3120 × 1440 screen |
| High quality | Full size, WebP 92 | Ultra HDR JPEG 92 | 4K HEVC, 25–30 Mbps | For TVs and monitors; about twice the space of Balanced |

Rules for every preset:

- Photos keep their EXIF data (copied with `ExifInterface`). HDR photos stay Ultra HDR (Android 14+).
- Videos keep the original frame rate, are 10-bit when the source is HDR, use VBR, and copy the audio
  unchanged.
- Files are only ever made smaller. If the result is not smaller than the original, the original is
  uploaded unchanged.

## Decisions

| Decision | Choice | Why |
| --- | --- | --- |
| Where it lives | A new, separate project | An existing general-purpose CMS backend was considered and rejected: it served uploads as public static files, shared one user role across apps, backed up whole volumes on every run, and would have shared one process with large uploads |
| Build or fork | Built from scratch; Immich is the reference for features, not the code | Immich is large (NestJS, SvelteKit, Flutter, machine learning) and built around storing originals. Shrinking before upload is the core feature here, and keeping a fork in sync costs more than writing a small focused server |
| Hosting model | A template people self-host | The project publishes code, Docker images and the APK. Nobody's photos are hosted by the project; each person runs their own server. The maintainer's own instance is deployed from the same images, with its domain, `.env` and data in a private deployment repo |
| Android stack | Native Kotlin, Jetpack Compose, Media3 | Only Android is needed; direct access to the hardware HEVC encoder, Ultra HDR and WorkManager. No Google Play Services, so F-Droid can build it |
| Server stack | TypeScript, Node 24, Fastify, SQLite by default (Postgres optional), tus uploads | Same language as the maintainer's other servers; one container for small installs |
| Licence | AGPL-3.0 | Free to use and fork; anyone hosting a modified version must share their changes |
| Development machine | MacBook (Apple Silicon) with Android Studio and an S24 Ultra for on-device tests | Everything builds on macOS; only hardware encoding and HDR need the real phone |
| Name | Fotobunker | Checked 2026-12-15: no GitHub repos and the `fotobunker` org name was free; nothing on F-Droid, npm or Docker Hub; fotobunker.app and .dev had no DNS records; fotobunker.com is parked. Unrelated businesses use the name (a photo studio in Saarland, a company in Moscow, a gallery in Slovenia), and an iOS vault app is called "Photo Bunker" |

## Design

- Sketch of the six screens (sign in, library, upload, viewer, albums, settings and admin):
  [Fotobunker — app sketch](https://claude.ai/artifact/QvrcuHSeLcousFxhLMtyqB) (private claude.ai
  artifact). The screen files are in [design/](design/README.md).
- Colours, fonts and corner radii are theme tokens in [design/theme.css](design/theme.css), with three
  themes: light (teal accent `#0F766E`), dark, and sand (burnt-orange accent, Fraunces headings, smaller
  radii). Every screen reads the tokens, so a new theme is one more block. The Android app maps the same
  tokens to a Compose colour scheme.
- The viewer is always dark, whatever the theme.

## Open questions

The technical plan and the backlog were written a day apart and disagree in three places. Settle these
before the backlog becomes issues.

1. **Server-side optimising.** The backlog has issue 18, "fallback optimiser for uploads that arrive
   unoptimised". The technical plan keeps transcoding on the phone only and has the server make
   thumbnails and poster frames. Recommendation: drop issue 18 from version 1.
2. **Where the API contract comes from.** The backlog has a hand-written `openapi/api.yaml`. The technical
   plan generates OpenAPI from TypeBox schemas in the server. Recommendation: generate it from the server
   and commit the output to `openapi/api.yaml`, so the Android client still builds from a file.
3. **F-Droid timing.** The backlog puts F-Droid metadata in Wave 4 (issue 25). The technical plan puts
   F-Droid after version 1. Recommendation: keep the Play-Services-free build in version 1 and submit to
   F-Droid after.

Still to do outside the code:

- [ ] Check trademarks for "Fotobunker" on TMview and USPTO, and the name on Google Play.
- [ ] Register the `fotobunker` GitHub organisation and fotobunker.app or fotobunker.dev.
- [ ] Create the private deployment repo for the maintainer's own instance.

## Milestones and waves

The technical plan's milestones group the backlog's waves:

| Milestone | Backlog waves | Done when |
| --- | --- | --- |
| M0 Foundations | Wave 0, Wave 1 | The phone logs in to the server running on the Mac |
| M1 Upload | Wave 2 (uploads, queue), Wave 3 (optimising) | A 4K clip from the S24 uploads smaller and looks the same |
| M2 Browse | Wave 2 (timeline), Wave 3 (viewer, albums) | A month of photos can be browsed on the phone |
| M3 Release | Wave 4 | Someone else installs it from the README |

## Working conventions

- `main` holds releases; `develop` is the integration branch. All work goes through pull requests
  against `develop`. Nobody pushes to `main` or `develop` directly, and the maintainer does the merges.
- These files in `docs/` are the source of truth from now on. The claude.ai docs they were exported from
  ([technical plan](https://claude.ai/artifact/W53i3SHxjs4HZyNDkEwgam),
  [repo layout and backlog](https://claude.ai/artifact/DyHJJTwN1JDWaZDaAfm1Uy)) are no longer updated.
