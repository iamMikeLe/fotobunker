# Fotobunker

Self-hosted photo and video storage for Android. The app shrinks photos and videos to phone-screen
quality before uploading, so they take less space on your phone and on your server. There is no
sign-up: the admin creates every account.

Status: in development. The Docker image is not published yet.

## How it works

- **Android app** (Kotlin, Jetpack Compose): optimises media on the phone (WebP and Ultra HDR JPEG for
  photos, HEVC for video), then uploads it in the background with resumable uploads.
- **Server** (TypeScript, Node 24, Fastify): login, uploads, thumbnails, timeline and albums. SQLite by
  default, PostgreSQL optional. Runs as one Docker container with one data folder.

Each install is your own: you run the server on your machine, and your media never leaves it.

## Documentation

- [Install](docs/install.md): Docker compose, HTTPS proxy examples
- [Configuration](docs/configuration.md): every environment variable
- [Backups](docs/backups.md): what to copy, and how to restore
- [Optimisation](docs/optimisation.md): the quality presets
- [Architecture](docs/architecture.md): components, data flow, sign-in

## Planned layout

```text
server/     Node server, Dockerfile
android/    Android app
docs/       self-hosting and API docs
```

## Development

Needs Node 24 (`.nvmrc`), JDK 21 and the Android SDK. See [CONTRIBUTING.md](CONTRIBUTING.md).

- `npm --prefix server ci` - install the server's dependencies
- `npm --prefix server run dev` - run the server on port 3000 against a temporary data folder
  (`curl localhost:3000/api/v1/health`)
- `npm --prefix server run typecheck`, `run lint`, `run format:check`, `test` - server checks
- `./gradlew -p android assembleDebug` - build the Android app; checks:
  `./gradlew -p android ktlintCheck lintDebug testDebugUnitTest`
- `scripts/check.sh` - all of the above in order; must pass before a PR

## License

[AGPL-3.0](LICENSE)
