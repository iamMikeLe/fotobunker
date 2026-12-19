# Repo layout and backlog

Fotobunker is an open-source, self-hosted photo and video library that optimises media on the phone
before upload, so both phone and server stay small. Each person runs their own copy on their own
server: the project publishes code, Docker images and an Android app, and never hosts anyone's photos.

See [decisions.md](decisions.md) for the decisions behind this backlog, including why there is no
server-side optimising, where `openapi/api.yaml` comes from, and when F-Droid is added.

## How people use it

- The server is published as a Docker image (amd64 and arm64) on GitHub Container Registry. Anyone runs
  it with `docker compose up` on their own machine, VPS, NAS or Raspberry Pi.
- The Android app is published on GitHub Releases (F-Droid comes after version 1). At sign-in it asks
  for the server address, so each user connects to their own server.
- The maintainer's own instance is deployed from the same public images. Its domain, `.env` and data stay
  in a private deployment repo, never in the public one.

## What sets it apart

- Optimises on the phone: 4000 px WebP photos, Ultra HDR JPEG for HDR photos, 1440p HEVC video by default.
- Light: one container plus SQLite by default; no machine learning, no Redis.
- No lock-in: files are stored in plain dated folders that stay usable without the app.

## Repository layout

One public monorepo holds the server, the Android app and the docs, so an API change and its client
change land in one PR. The OpenAPI spec is the contract between them: the server generates it from its
TypeBox schemas into `openapi/api.yaml`, and the Android API client is generated from that file.

```text
fotobunker/
├── README.md                 what it is, screenshots, quick start
├── LICENSE                   AGPL-3.0
├── CONTRIBUTING.md
├── SECURITY.md               how to report a vulnerability privately
├── CHANGELOG.md
├── docker-compose.yml        quick start: server + SQLite
├── docker-compose.postgres.yml
├── .env.example
├── .github/
│   ├── workflows/            check, release-images, release-apk
│   ├── ISSUE_TEMPLATE/
│   ├── dependabot.yml
│   └── pull_request_template.md
├── openapi/
│   └── api.yaml              API contract v1, generated from the server, committed
├── server/
│   ├── Dockerfile
│   ├── package.json
│   ├── scripts/              dev server, seed data, OpenAPI generation
│   ├── src/
│   │   ├── main.ts           start-up
│   │   ├── config/           environment variables, validated at start
│   │   ├── database/         schema and migrations (SQLite and Postgres)
│   │   ├── api/              OpenAPI document, error shape, security headers
│   │   ├── auth/             sign-in, sessions, rate limits, first-run admin setup
│   │   ├── users/            admin user management, removal and final deletion
│   │   ├── uploads/          tus resumable uploads, duplicate check
│   │   ├── media/            timeline listing, metadata, trash
│   │   ├── albums/
│   │   ├── presets/          optimisation presets the apps download, admin-set default
│   │   ├── settings/         server-wide settings store
│   │   ├── processing/       job queue: thumbnails, previews and video posters
│   │   ├── storage/          storage interface, local disk driver, storage reports
│   │   ├── streaming/        authenticated file serving with range requests
│   │   └── health/
│   └── test/                 integration tests against a temporary SQLite file and folder
├── android/
│   ├── build.gradle.kts
│   └── app/src/main/kotlin/app/fotobunker/
│       ├── api/              client generated from openapi/api.yaml (into build/)
│       ├── signin/           server address, sign-in
│       ├── session/          tokens, secure storage, refresh
│       ├── navigation/       screens and bottom bar
│       ├── theme/            light, dark and sand
│       ├── database/         Room: the upload queue
│       ├── library/          timeline grid, storage card
│       ├── viewer/           photo zoom, video player (Media3)
│       ├── albums/
│       ├── trash/
│       ├── upload/           picker, queue, background uploads (WorkManager), free up space
│       ├── optimise/         photo (WebP, Ultra HDR) and video (Media3 Transformer)
│       ├── settings/         presets, upload rules, camera backup
│       └── admin/            users, quotas, default preset
├── samples/                  test photos and videos (Git LFS)
├── docs/
│   ├── decisions.md, technical-plan.md, backlog.md
│   ├── install.md            Docker, reverse proxy examples (Caddy, nginx, Traefik)
│   ├── configuration.md
│   ├── backups.md
│   ├── optimisation.md       what each preset does and why
│   ├── architecture.md
│   ├── seed.md, releasing.md
│   └── design/, screenshots/
└── scripts/                  development helpers: check, seed data, release notes, sample media
```

**Files on disk** follow `library/<user>/<yyyy>/<mm>/<yyyymmdd>_<hhmmss>_<media id>.<ext>`, for example
`library/anna/2026/12/20261212_141000_3f2b8c1e-5a47-4d0e-9c1b-7e6a2d4f8b90.webp`. Thumbnails sit in a
separate `cache/` folder that the server can rebuild, so backups only need `library/` and the database.

## Backlog

The first public release is 26 issues in five waves, about 32 developer-days, or roughly 2.5–3.5 weeks
with parallel agents. Wave 0 runs in order; inside later waves the issues touch separate folders and run
in parallel. Every estimate includes a test for the main path and one failure case.

### Wave 0 · Foundation (in order)

| # | Issue | Days |
| --- | --- | --- |
| 1 | Repo: skeleton, AGPL-3.0 license, README stub, server and Android CI | 0.5 |
| 2 | API: TypeBox schemas for auth, users, uploads, media, albums, presets; OpenAPI generated and committed to `openapi/api.yaml`; CI fails when the committed file is out of date | 1 |
| 3 | Server: database schema and migrations for SQLite and Postgres | 1 |

### Wave 1 · Server core and app skeleton

| # | Issue | Days |
| --- | --- | --- |
| 4 | Server: config from environment variables, Docker image, compose quick start | 1 |
| 5 | Server: sign-in, sessions, rate limits, first-run admin setup, no sign-up route | 1.5 |
| 6 | Server: admin user management (create, disable, reset password) | 1 |
| 7 | Server: storage interface and local disk driver with dated folders | 1 |
| 8 | Android: Compose skeleton, navigation, sign-in with server address, secure token storage | 1.5 |
| 9 | Android: API client generated from the OpenAPI spec | 0.5 |

### Wave 2 · Upload and browse

| # | Issue | Days |
| --- | --- | --- |
| 10 | Server: resumable uploads (tus), duplicate check by checksum, metadata saved | 1.5 |
| 11 | Server: job queue for thumbnails and video posters (sharp, ffmpeg) | 1 |
| 12 | Server: timeline listing with paging, delete, authenticated serving with range requests | 1.5 |
| 13 | Android: library timeline grid with thumbnails | 1.5 |
| 14 | Android: upload queue with picker, background uploads, resume, Wi-Fi and charging rules | 2.5 |

### Wave 3 · Optimise and view

| # | Issue | Days |
| --- | --- | --- |
| 15 | Server: presets endpoint with admin-set defaults (Space saver, Balanced, High quality) | 0.5 |
| 16 | Android: photo optimising to WebP, Ultra HDR JPEG kept for HDR photos, EXIF copied | 1.5 |
| 17 | Android: video optimising with Media3 Transformer (1440p HEVC, HDR kept, same fps, audio copied) | 2.5 |
| 19 | Android: viewer with photo zoom, video seeking and info panel | 1.5 |
| 20 | Android: free up phone space after the server confirms each upload | 1 |
| 21 | Server and Android: albums | 2 |

### Wave 4 · Release readiness

| # | Issue | Days |
| --- | --- | --- |
| 22 | Android: settings and admin screens | 1 |
| 23 | Docs: install, reverse proxy examples, configuration, backups, presets | 1.5 |
| 24 | Repo: release pipeline (multi-arch images to GHCR, signed APK to GitHub Releases, changelog) | 1 |
| 25 | Android: build without Google Play Services, APK shipped on GitHub Releases | 1 |
| 26 | Server: security pass on auth, file access and upload limits; SECURITY.md | 1 |
| 27 | Repo: README with screenshots, quick start and demo seed data | 0.5 |

Issue 18 (a server-side fallback optimiser) was dropped from version 1; numbers are kept so references
stay valid. See [decisions.md](decisions.md#decisions).

Left for after the first release: web viewer, iOS app, search, map view, S3-compatible storage, public
share links, F-Droid metadata and submission.
