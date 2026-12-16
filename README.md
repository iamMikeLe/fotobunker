# Fotobunker

Self-hosted photo and video storage for Android. The app shrinks photos and videos to phone-screen
quality before uploading, so they take less space on your phone and on your server. There is no
sign-up: the admin creates every account.

Status: planning. Nothing to install yet.

## How it works

- **Android app** (Kotlin, Jetpack Compose): optimises media on the phone (WebP and Ultra HDR JPEG for
  photos, HEVC for video), then uploads it in the background with resumable uploads.
- **Server** (TypeScript, Node 24, Fastify): login, uploads, thumbnails, timeline and albums. SQLite by
  default, PostgreSQL optional. Runs as one Docker container with one data folder.

Each install is your own: you run the server on your machine, and your media never leaves it.

## Planned layout

```text
server/     Node server, Dockerfile
android/    Android app
docs/       self-hosting and API docs
```

## License

[AGPL-3.0](LICENSE)
