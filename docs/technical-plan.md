# Technical plan

Fotobunker is an Android app (Kotlin) plus a self-hosted server (TypeScript on Node 24) that runs in
Docker. The phone shrinks each photo and video before upload, so the server stores phone-ready copies
only. Everything can be built and tested on a MacBook, and there is no iPhone app.

Key decisions:

- **Android only, native Kotlin.** No cross-platform layer. That gives direct access to Media3
  Transformer, the hardware HEVC encoder, Ultra HDR and WorkManager, which carry the optimisation work.
- **The phone does the heavy work.** Compression runs on the phone, so the server needs no GPU and can
  run on a Raspberry Pi 5 or a small VPS.
- **The server stays small.** It handles login, upload, file storage, thumbnails and the media list. No
  machine learning in version 1.
- **One container for self-hosters.** SQLite by default, a single volume for data, and
  `docker compose up` to start.
- **Open source under AGPL-3.0**, with a public HTTP API described in OpenAPI so others can build clients.

## Developing on a MacBook

Both parts can be built and run on a MacBook. Android Studio and its emulator run natively on Apple
Silicon, and Android has no Mac-only build steps like iOS does. The one thing a Mac can't fully test is
the phone's hardware video encoder, so check encoding on the S24 Ultra itself.

| Need | On the Mac |
| --- | --- |
| Android IDE and build | Android Studio (includes JDK 21 and Gradle), native on Apple Silicon |
| Emulator | Pixel images for arm64, hardware-accelerated. Good for UI, login, the upload queue and the timeline |
| Real phone | S24 Ultra over USB-C, or Wireless debugging (Settings, then Developer options) |
| Phone to the Mac's server | `adb reverse tcp:3000 tcp:3000` lets the phone reach `localhost:3000`. The emulator reaches the Mac at `10.0.2.2` |
| Server | Node 24 and `ffmpeg` from Homebrew. The `sharp` image library has native arm64 builds |
| Containers | Docker Desktop or OrbStack. `docker buildx` builds images for both amd64 and arm64 |
| Test media | Real HDR photos and 4K/60 HEVC clips from the S24, copied into the emulator with `adb push` |

Test these on the real phone, not the emulator:

- Hardware HEVC encoding speed, and 10-bit HDR output.
- Ultra HDR photos (the gain map) and how they look on the phone screen.
- Background upload when the screen is off, and Samsung's battery limits on background work.
- Memory use while transcoding a long 4K video.

Android blocks plain `http://` by default. The debug build allows it for `localhost` and `10.0.2.2` only,
and the release build requires HTTPS.

## Tech stack

The stack below is the recommendation. Each choice favours the smallest set of parts a self-hoster has
to run.

**Android app**

| Area | Choice | Why |
| --- | --- | --- |
| Language and UI | Kotlin, Jetpack Compose, Material 3 | Standard modern Android, supports the theme tokens from the sketch |
| Minimum Android | Android 10 (API 29); Ultra HDR saved on Android 14+ | Covers most phones in use; HDR photos need API 34 |
| Video optimisation | Media3 Transformer | Hardware HEVC encoding, HDR kept, no ffmpeg on the phone |
| Photo optimisation | Android `Bitmap` / `ImageDecoder`, WebP encode, Jetpack `Gainmap` for Ultra HDR, `ExifInterface` | Built into the platform, no native libraries |
| Background upload | WorkManager plus a small tus client on OkHttp (the Android tus library is not needed for create, offset and chunk, and this one sends the app's sign-in token and refreshes it) | Survives restarts and resumes after network drops |
| Network | OkHttp, Retrofit, kotlinx.serialization | Common, well tested, matches the OpenAPI contract |
| Local data | Room (SQLite) | The upload queue (cleared when a different account signs in) |
| Images in the UI | Coil 3 | Thumbnail grid with memory and disk cache |
| Video playback | Media3 ExoPlayer | HEVC and HDR playback, streams from the server |
| Dependency injection | Hilt | Standard for Compose apps |
| Login storage | Jetpack DataStore with Android Keystore encryption | Refresh token never stored in plain text |
| Build and CI | Gradle (Kotlin DSL), version catalog, GitHub Actions | Builds on a Mac and in CI; F-Droid can build it from source |

**Server**

| Area | Choice | Why |
| --- | --- | --- |
| Runtime | Node 24, TypeScript (strict) | Same language as the maintainer's other servers |
| HTTP framework | Fastify | Fast, schema-first, generates OpenAPI |
| Validation and API contract | TypeBox schemas, served as OpenAPI 3.1 and committed to `openapi/api.yaml` | One source for validation, docs and the Android client; CI fails when the committed file is out of date |
| Database | SQLite by default (`better-sqlite3`), PostgreSQL optional; Drizzle ORM and migrations | One file for small installs, Postgres for larger ones |
| Uploads | tus protocol (`@tus/server` with the file store) | Resumable multi-GB uploads over mobile data |
| Thumbnails and previews | `sharp` for photos, `ffmpeg` for a video poster frame | Only small images are made on the server |
| Background jobs | A job table in the database, run by a small worker in the same process | No Redis to run |
| Auth | Argon2id password hashes, short-lived access token plus a rotating refresh token | No sign-up route; the admin creates users |
| Storage | Local disk driver behind a `Storage` interface; S3 driver later | Plain folders a user can browse and back up |
| Web admin (later) | Small SvelteKit or plain HTML page served by the server | Add users, see storage; not needed for version 1 |
| Tests | Vitest, Fastify `inject`, a temporary SQLite file | Fast, no running server needed |
| Packaging | One multi-arch Docker image on GHCR, `docker-compose.yml` example | amd64 and arm64 (Raspberry Pi, ARM VPS) |

Considered and left out: Flutter or React Native (iPhone isn't needed, and Media3 and Ultra HDR are
easier from Kotlin); Go for the server (good fit, but TypeScript matches the maintainer's other
projects); Redis queues (one more service for self-hosters).

## Architecture

The phone shrinks media; the server only stores and serves it.

```text
┌─ Android app (Kotlin) ──────────────────────────────────────────────────────┐
│  Screens                  →  Optimiser                →  Upload queue        │
│  Compose UI, Coil            Media3 Transformer: HEVC    WorkManager + Room  │
│  ExoPlayer for video         WebP, Ultra HDR JPEG        tus client, resumes │
└──────────────────────────────────────┬──────────────────────────────────────┘
                                       │ HTTPS with access token
                         ┌─────────────┴─────────────┐
                         │ HTTPS proxy: Caddy or own │
                         └─────────────┬─────────────┘
                                       │ upload chunks, timeline, files
┌─ Fotobunker server: one Docker container ───────────────────────────────────┐
│  API (Fastify)               Uploads (tus)            →  Job worker          │
│  login, media, albums,       checksum, quota checks      sharp: thumbnails   │
│  admin; OpenAPI contract     writes into library/        ffmpeg: posters     │
└──────────────────────────────────────┬──────────────────────────────────────┘
                                       │ files and database
┌─ /data volume on the host ──────────────────────────────────────────────────┐
│  library/                    cache/                      fotobunker.db       │
│  user/year/month/file        thumbnails, rebuildable     SQLite or Postgres  │
└─────────────────────────────────────────────────────────────────────────────┘
```

Transcoding happens only on the phone; the server's job worker makes small thumbnails and poster frames,
nothing more. Everything a self-hoster must back up sits in one `/data` folder.

## Data model and API

Seven tables cover version 1. Media files live on disk; the database holds only what is needed to list,
find and protect them.

| Table | Main columns |
| --- | --- |
| `users` | id, username, password_hash, role (`admin` or `user`), quota_bytes, created_at, disabled_at, removed_at, purge_started_at |
| `sessions` | id, user_id, refresh_token_hash, device_name, expires_at, last_used_at |
| `media` | id, user_id, kind (photo or video), path, sha256, original_sha256 (nullable), bytes, width, height, duration_ms, taken_at, timezone, mime, hdr, preset, original_bytes, gps (nullable), created_at, deleted_at |
| `albums` | id, user_id, name, cover_media_id, created_at |
| `album_media` | album_id, media_id, added_at |
| `jobs` | id, type, payload, status, attempts, run_after, error |
| `settings` | key, value, updated_at (server-wide settings, such as the default preset) |

- `sha256` is unique per user, so the same file is never stored twice. `original_sha256` is the checksum
  of the file as it was on the phone when what was uploaded is a smaller copy, so the check also finds
  a file that was uploaded before.
- `original_bytes` and `preset` record how much the phone saved, which feeds the storage screen.
- `deleted_at` keeps a 30-day trash before files are removed from disk.
- `removed_at` puts a user in a 30-day bin; see "Removing a user" below. `disabled_at` is a separate
  state and is kept through a removal and a restore.

**API (all under `/api/v1`, JSON, bearer token)**

| Method and path | Does |
| --- | --- |
| `POST /auth/login` | Username and password in, access and refresh tokens out |
| `POST /auth/refresh`, `POST /auth/logout` | Rotate or revoke the refresh token |
| `POST /uploads` (tus) | Start a resumable upload with the metadata and checksum |
| `HEAD /uploads/:id` (tus) | Ask how much of an upload the server has |
| `PATCH /uploads/:id` (tus) | Send the next chunk |
| `GET /media/check?sha256=` | Skip the upload when the file is already on the server; answers `{ mediaId }`, null when it is not |
| `GET /media?before=&limit=` | Timeline page, newest first, cursor-based |
| `GET /media/trash?before=&limit=` | Trash page, most recently deleted first |
| `GET /media/:id/thumb`, `/preview`, `/file` | Thumbnail, screen-size preview, full file (video supports HTTP range requests) |
| `DELETE /media/:id`, `POST /media/:id/restore` | Move to trash, bring back |
| `GET/POST/PATCH/DELETE /albums…` | Albums and their media |
| `GET /presets` | The optimisation presets and the default |
| `GET /me/storage` | Used space, saved space, quota |
| `GET/PATCH /admin/settings` | Admin only: read and change the default preset |
| `GET /admin/storage` | Admin only: how much space each user takes |
| `GET/POST/PATCH /admin/users` | Admin only: list, add, disable users, reset passwords |
| `DELETE /admin/users/:id`, `POST /admin/users/:id/restore` | Admin only: move a user to the bin, bring them back |
| `GET /health`, `GET /openapi.json` | Health check, API contract |

## Removing a user

An admin can remove a user; they cannot remove themselves or the last active admin (checked in the same
transaction that removes, with the admins locked, so two admins removing each other at once leave one).

- **In the bin (30 days).** Removing sets `removed_at` and deletes the user's sessions in one transaction.
  The person cannot sign in (the answer and the timing are those of a wrong password), their access
  tokens stop working at once, and an upload that finishes after the removal is refused. Nothing is
  deleted. The list of users carries `removedAt` and `deletesAt`; an admin cannot change a removed user
  except to restore them. Their media still count in the server's storage, and their username stays taken.
- **Their own trash.** The trash sweep skips a removed user, so what they had in the trash is still
  there after a restore. Restoring moves the deletion time of the items that were in their trash by the
  time spent in the bin, so the trash days that were left stay left. Items that were already past their 30
  days when the user was removed are not brought back; the sweep deletes them after the restore.
- **Restore.** Within the 30 days only, and only if the final deletion has not started. The user comes back
  with photos, albums and trash as they were, and as disabled if they were disabled before. Their sessions
  are gone, so they sign in again.
- **Deleting for good.** A sweep at start and every hour deletes the users removed 30 days ago, one
  at a time: it first marks the user (`purge_started_at`; from then on a restore is refused, so a restore
  and the deletion cannot both succeed), then sessions, unfinished uploads, and the media in batches of
  100: the files (original, thumbnail, poster frame) first, then the rows with their queued jobs, then
  the albums and finally the user row, which is only deleted when no media row is left. A file that cannot be deleted keeps its row and the user row and is retried next hour; the other files go on. The cache files are deleted once more after their rows, because a thumbnail job that was writing meanwhile can put them back, and each item's cache folder goes with them. At the end the sweep walks the person's own `library/<username>` folder on disk and removes the empty folders from the deepest up, with `rmdir` only (never a file, never through a symlink, never outside that folder); folders left by an interrupted run go too. This happens before the user row, so a new user with the same name cannot meet a half-removed folder. A shutdown stops the sweep at the next item or folder, and the next start continues. A file is thus
  never left without a row, whatever stops the sweep; a run that stops continues from where it was.
  Paths come from the stored path and the media id, never from a name. A failing user is logged (id and
  error code only) and tried again at the next run, and the others go on.
- **Two processes, or a clock change.** Every step can be repeated, so two servers on one database do
  the same work twice and end in the same state. The sweep trusts the server's clock: a clock moved
  forward deletes the users it makes 30 days old at the next run; a clock moved back only delays it.
- **A restored backup.** A user removed more than 30 days before the restore is deleted at the next
  start, files included. See `backups.md`.

## Upload and optimisation on the phone

Each item runs through the same steps in a WorkManager job, one at a time. Files are only shrunk, never
enlarged, and the phone's copy is deleted only after the server confirms it.

1. **Pick.** The user picks items, or auto-backup finds new ones in the camera folders through
   `MediaStore`.
2. **Hash.** The app computes SHA-256 of the original and asks the server whether it already has it. If
   it does, the item is marked done.
3. **Optimise** with the chosen preset (Balanced by default; all presets are in
   [decisions.md](decisions.md#quality-target-and-presets)):
    1. Photo: decode, scale the long side to 4000 px, encode WebP at quality 90, copy EXIF and GPS.
    2. HDR photo: keep the gain map and save Ultra HDR JPEG at quality 90.
    3. Video: Media3 Transformer to 1440p HEVC, 10-bit if the source is HDR, same frame rate, 12 Mbps at
       30 fps or 18 Mbps at 60 fps, audio copied.
    4. If the result is not smaller than the original, upload the original unchanged.
4. **Upload** the result with tus in 8 MB chunks. Wi-Fi only by default; charging-only is an option for
   videos.
5. **Confirm.** The server checks the size and checksum, writes the file into the library folder and
   queues a thumbnail job.
6. **Free space (optional).** After confirmation, the app can delete the phone copy. Android asks the
   user to approve each batch of deletions.

Optimised files go to the app's cache folder and are deleted after upload. A crash mid-way restarts from
step 3 for that item.

## Security

Every file is served through an authenticated route that checks the owner; nothing in the library is a
public static file.

- **No sign-up.** On first start the server creates the admin from `ADMIN_USERNAME` and
  `ADMIN_PASSWORD` when there are no users yet; they are ignored afterwards. After that, only the admin
  adds users.
- **Passwords** are hashed with Argon2id. Login is rate-limited per network (an IPv6 /64 counts as one), per account, and per network and
  account together. A network that signed in to an account before is not held to the account-wide count.
- **Tokens.** The access token lives 15 minutes. The refresh token is stored hashed, rotates on every
  use, and is revoked on logout or when the admin disables the user.
- **Media URLs** need the bearer token. The video player sends it with every range request.
  *Not built:* a signed URL that expires after a few minutes is a possible later option for players that
  cannot send a header; version 1 has none.
- **Uploads** check the declared size against the user's quota before accepting data, and check the
  file's real type, not just its name.
- **HTTPS** is expected in front of the server (Caddy example in the repo). The app refuses plain HTTP in
  release builds.
- **Paths** on disk are built by the server from ids and dates, never from file names the client sends.
- **Dependencies** are checked by Dependabot, and images are scanned in CI.

## Deployment and self-hosting

A self-hoster runs one container with one data volume behind their own HTTPS proxy. The maintainer's
own server is just one more install of the same image.

```yaml
services:
  fotobunker:
    image: ghcr.io/iammikele/fotobunker-server:latest
    restart: unless-stopped
    environment:
      PUBLIC_URL: https://photos.example.com
      ADMIN_USERNAME: admin
      ADMIN_PASSWORD: change-me
    volumes:
      - ./data:/data
    ports:
      - "127.0.0.1:3000:3000"
```

- **`/data` layout:** `library/<user>/<yyyy>/<mm>/<file>` for media, `cache/` for thumbnails (can be
  deleted and rebuilt), `fotobunker.db` for SQLite.
- **Backups:** copy `library/` and the database file. Because files never change after upload, `rsync`
  or `restic` only sends new files. A built-in `fotobunker backup-db` command makes a safe copy of the
  database while the server runs.
- **Updates:** pull the new image; migrations run on start. Breaking changes only on a major version.
- **Size:** HEIC and AVIF photos need up to about 1.5 GB to make a thumbnail (see
  [optimisation.md](optimisation.md#heic-and-avif-photos)); otherwise a Raspberry Pi 5 or the smallest VPS is enough, since the
  phone does the transcoding.
- **Releases:** GitHub Actions builds the image for amd64 and arm64 on each tag, and the APK is attached
  to the GitHub release. The APK is built without Google Play Services; F-Droid metadata and submission,
  and Google Play, come after version 1.

## Testing

Each layer gets tests that run on the Mac and in CI; only the media checks need the real phone.

| Layer | Server | Android |
| --- | --- | --- |
| Unit | Vitest: path building, presets, token rotation, quota checks | JUnit: preset maths (target size, bitrate), queue state machine |
| Integration | Fastify `inject` against a temporary SQLite file and a temporary data folder | Room DAO tests; repository tests with MockWebServer |
| End to end | A tus upload, then list, fetch and delete, against the Docker image | Compose UI tests on the emulator: login, upload queue, timeline |
| On device | Not needed | Instrumented tests on the S24 with sample HDR photos and 4K/60 clips: output size, resolution, bit depth, EXIF kept |

A small set of sample files (one SDR photo, one 4K/60 HDR clip, one portrait video) lives in the repo
with Git LFS, so every check uses the same input. There is no Ultra HDR sample file: the on-device test
makes one when it runs (see [samples/README.md](../samples/README.md)).

## Milestones and risks

Version 1 ships in four milestones, each checked on the phone. They group the waves in the
[backlog](backlog.md) (about 32 dev-days); the mapping is in
[decisions.md](decisions.md#milestones-and-waves).

| Milestone | Builds | Done when |
| --- | --- | --- |
| M0 Foundations | Repo, CI, licence; server skeleton, SQLite; login, admin user | The phone logs in to the Mac's server |
| M1 Upload | Presets on the phone; tus upload queue; skip duplicates | A 4K clip from the S24 uploads smaller and looks the same |
| M2 Browse | Timeline, thumbnails; photo and video viewer; albums, trash | A month of photos can be browsed on the phone |
| M3 Release | Docker image on GHCR; APK on GitHub; setup and backup docs | Someone else installs it from the README |

After version 1: web admin page, S3 storage, F-Droid and Google Play.

| Risk | Effect | Fallback |
| --- | --- | --- |
| Samsung stops background uploads to save battery | Uploads stall when the screen is off | Foreground service with a progress notification; guide the user to turn off battery limits for the app |
| HDR video looks washed out after transcoding | Quality loss on the S24 screen | Test 10-bit HEVC on the phone in M1; if it fails, upload HDR clips unchanged |
| Ultra HDR gain map lost when scaling | HDR photos look flat | Keep the original JPEG for HDR photos until the gain-map path works |
| Transcoding a long 4K video runs out of memory or overheats the phone | Upload fails or is very slow | Charging-only option for videos; process one at a time |
| Media3 Transformer API changes | Rework of the optimiser | Pin the Media3 version; upgrade on purpose |
| Disk fills up on a small server | Uploads fail | Quotas per user; storage shown in the app; checks before accepting an upload |
