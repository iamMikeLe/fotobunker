# Fotobunker

Self-hosted photo and video storage for Android. The app shrinks photos and videos to phone-screen
quality before uploading, so they take less space on your phone and on your server. There is no
sign-up: the admin creates every account. Each install is your own: you run the server on your machine,
and your media never leaves it.

<p>
  <img src="docs/screenshots/library-light.webp" alt="Library grid, light theme" width="190">
  <img src="docs/screenshots/library-dark.webp" alt="Library grid, dark theme" width="190">
  <img src="docs/screenshots/viewer.webp" alt="Photo viewer" width="190">
  <img src="docs/screenshots/albums.webp" alt="Albums" width="190">
</p>
<p>
  <img src="docs/screenshots/upload-queue.webp" alt="Upload queue" width="190">
  <img src="docs/screenshots/settings-light.webp" alt="Settings, light theme" width="190">
  <img src="docs/screenshots/settings-dark.webp" alt="Settings, dark theme" width="190">
</p>

The screenshots show generated demo pictures from the [seed script](docs/seed.md), not real photos.

## Quick start

You need Docker with the compose plugin. Three commands start the server with SQLite:

```sh
git clone https://github.com/iamMikeLe/fotobunker.git && cd fotobunker
cp .env.example .env   # then set PUBLIC_URL, ADMIN_USERNAME and ADMIN_PASSWORD
mkdir -p data && sudo chown 1000:1000 data && docker compose up -d
```

Check it with `curl http://127.0.0.1:3000/api/v1/health`. Until the server image is published, build it
first with `docker build -t ghcr.io/iammikele/fotobunker-server:latest server`. HTTPS in front of the
server, PostgreSQL and updates are in [docs/install.md](docs/install.md).

## The Android app

Download the APK from the [releases page](https://github.com/iamMikeLe/fotobunker/releases), install it
and sign in with the server address and the account your admin created. The release app only talks to
`https://` addresses, so put the server behind HTTPS first (see [docs/install.md](docs/install.md)). It
does not use Google Play Services.

## How it works

- **Android app** (Kotlin, Jetpack Compose): optimises media on the phone (WebP and Ultra HDR JPEG for
  photos, HEVC for video), then uploads it in the background with resumable uploads.
- **Server** (TypeScript, Node 24, Fastify): login, uploads, thumbnails, timeline and albums. SQLite by
  default, PostgreSQL optional. Runs as one Docker container with one data folder.

## Documentation

- [Install](docs/install.md): Docker compose, HTTPS proxy examples
- [Configuration](docs/configuration.md): every environment variable
- [Backups](docs/backups.md): what to copy, and how to restore
- [Optimisation](docs/optimisation.md): the quality presets
- [Architecture](docs/architecture.md): components, data flow, sign-in
- [Demo data](docs/seed.md): fill a local server with generated pictures

## Development

Needs Node 24 (`.nvmrc`), JDK 21 and the Android SDK. See [CONTRIBUTING.md](CONTRIBUTING.md).

```text
server/     Node server, Dockerfile
android/    Android app
openapi/    api.yaml, generated from the server's schemas
docs/       self-hosting docs, design, screenshots
scripts/    check.sh, seed.sh, sample media
```

- `npm --prefix server ci` - install the server's dependencies
- `npm --prefix server run dev` - run the server on port 3000 against a temporary data folder
  (`curl localhost:3000/api/v1/health`)
- `npm --prefix server run typecheck`, `run lint`, `run format:check`, `run openapi:check`, `test` -
  server checks
- `./gradlew -p android assembleDebug` - build the Android app; checks:
  `./gradlew -p android ktlintCheck lintDebug testDebugUnitTest`
- `scripts/check.sh` - all of the above in order; must pass before a PR

## Status

Version 1 is feature complete: sign-in, resumable uploads, optimisation presets, library, viewer, albums,
trash, settings and admin tools. It has not been released yet. Features that depend on real phone
hardware, such as HEVC encoding, 10-bit HDR and background uploads, are still being checked on devices,
so expect rough edges.

## License

[AGPL-3.0](LICENSE)
