# Architecture

Fotobunker is an Android app and a small server. The phone shrinks media; the server stores and serves
it. The reasons behind these choices are in [decisions.md](decisions.md); the full stack is in
[technical-plan.md](technical-plan.md).

## Components

- **Android app** (Kotlin, Jetpack Compose, Media3): picks photos and videos, optimises them with the
  chosen preset, and uploads them in the background. It also shows the library.
- **HTTPS proxy** (Caddy, nginx or Traefik, yours): ends TLS and passes requests to the server. See
  [install.md](install.md).
- **Server** (TypeScript, Node 24, Fastify), one process in one container:
  - the API under `/api/v1`: sign-in, users, uploads, media, albums, presets, storage report, health;
  - the upload endpoint (tus, resumable);
  - a job worker, run from a job table in the database, that makes thumbnails, previews and video poster
    frames (`sharp` for photos, `ffmpeg` for videos);
  - a storage layer over the local disk.
- **Database**: SQLite (default) or PostgreSQL. Holds users, sessions, media records, albums, jobs and server settings.
- **Data folder** `/data`: `library/` with the media files, `cache/` with thumbnails and previews, and
  the SQLite file.

There is no Redis and no machine learning. The API contract is generated from the server's schemas into
`openapi/api.yaml`, and the app's client is generated from that file.

## From phone to library

```text
phone: pick -> optimise (preset) -> tus upload
                                         |
                                  HTTPS proxy
                                         |
server: check token -> write file to library/<user>/<yyyy>/<mm>/ -> save record
                                         |
                              queue a job -> thumbnail, preview, poster in cache/
                                         |
phone: timeline and viewer <- authenticated routes serve thumbnails and files
```

1. The app optimises the file on the phone. If the result is not smaller than the original, the original
   is sent as it is. The server never transcodes.
2. The app uploads with the tus protocol at `/api/v1/uploads`, in chunks that resume after a dropped
   connection. The upload carries metadata such as the file's SHA-256, so the server can recognise a
   file it already has.
3. The server writes the file under `library/<username>/<yyyy>/<mm>/`. The path is built from the
   username, the media id and the date taken, never from a file name the client sent.
4. The server queues a job. The worker makes the thumbnail and preview (and a poster frame for a video)
   in `cache/`. If a job fails it is tried again. A thumbnail or preview that is missing is queued again
   when the app asks for it.
5. The app lists the media in a timeline, newest first, and fetches thumbnails, previews and files from
   the server. Deleted items go to a trash and stay there for 30 days; an hourly sweep then removes their files.

When the last chunk arrives, the server checks the size, the type (read from the file's bytes) and the
SHA-256 before it files the file, so that answer can take a while for a large file. A file the user
already has is not stored twice; the existing media is returned. Unfinished uploads are removed 24
hours after they were created.

## Who can do what

- **No sign-up.** On the first start the server creates the admin from `ADMIN_USERNAME` and
  `ADMIN_PASSWORD`. After that only the admin adds users.
- **Sign-in** takes a username and password (hashed with Argon2id) and returns an access token and a
  refresh token. The access token lasts 15 minutes. The refresh token lasts 90 days, is stored hashed,
  and changes on every use. Logging out, or an admin disabling a user, ends the session.
- **Rate limits** apply to sign-in, per network, per username, and per network and username together.
  Behind a proxy, set `TRUST_PROXY` so they see each visitor; see [configuration.md](configuration.md#trust_proxy).
- **Every file goes through an authenticated route** that checks the owner. Nothing in the library is a
  public static file, so a leaked link to a file does not work without a token.
- **Roles**: `admin` (manage users, set the default preset, see storage) and `user` (their own
  library).
