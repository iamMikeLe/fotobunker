# Changelog

All notable changes to Fotobunker. The format follows [Keep a Changelog](https://keepachangelog.com),
and versions follow [semantic versioning](https://semver.org). A release's notes are its section here;
the release workflow publishes that section with the APK.

## [Unreleased]

First version in progress. Nothing has been released yet.

### Library and viewer
- A timeline of your photos and videos, newest first, with thumbnails. Pick several items to add them to
  an album.
- A viewer with pinch, drag and double-tap zoom, video playback with seeking, and an info panel (date,
  size, how much space optimising saved, preset, HDR) and a delete button that moves the item to the
  trash. It is always dark and keeps its place when you turn the phone.
- Thumbnails and previews for photos, including HEIC and AVIF, and poster frames for videos, including
  HDR videos.
- Every file is served only to its owner. Nothing in the library is a public link.

### Albums
- Create, rename and delete albums. Add photos and videos from the library; inside the album, remove them
  or choose one as the cover. The viewer pages through the album you opened it from.

### Trash
- Deleted photos and videos stay in the trash for 30 days, with the days left shown, and can be restored.
  After that the server deletes them.

### Uploading and optimising
- Optimising on the phone: photos become WebP (HDR photos stay Ultra HDR JPEG) with their date, location
  and EXIF data kept, and videos become HEVC at the same frame rate, 10-bit for HDR. A file that does not
  get smaller is uploaded unchanged, and so is a motion photo, so its video is kept.
- Three presets, Space saver, Balanced and High quality. The admin chooses the default and each person
  can choose their own.
- Uploads run in the background. They resume after a bad connection or a restart, skip files the server
  already has, and wait for Wi-Fi (or the charger, for videos) as you choose.
- An upload queue that shows each item's progress and what went wrong, with retry.
- Automatic backup of new photos and videos from the camera folders.
- A photo you pick by hand is traced to its original on the phone, so it keeps its location and file name.
- Signing in as a different account clears the upload queue, so one person's photos never go to another's
  library.

### Freeing up space
- After the server has confirmed an upload, the app can delete the phone's copy or move it to the phone's
  trash. It checks each file again first, and nothing is removed before you confirm, in the app and in
  Android's own prompt. Then it shows how much space it freed.

### Users and admin
- No sign-up: the admin creates every account, and can disable a user, reset a password and set a
  storage quota.
- Removing a user puts them in a bin for 30 days and signs them out. Restoring them within 30 days brings
  back their photos, albums and trash. After that they are deleted for good, with their files.
- The admin sees how much space each person uses. Everyone sees their own use and what optimising saved.
- Sign-in limits per network and per account, so one visitor cannot lock out everyone. Passwords are
  stored with Argon2id.
- The app has a light, dark and sand theme, and does not use Google Play Services.

### Hosting
- The server is one Docker container with one data folder, on SQLite or PostgreSQL, for amd64 and
  arm64. A quick start with Docker Compose and example proxy setups for Caddy, nginx and Traefik.
- `fotobunker backup-db` makes a safe copy of the SQLite database while the server runs.
- Settings through environment variables, checked at start; `LOG_LEVEL` and `TRUST_PROXY` for logging
  and for running behind a proxy. The server stops cleanly when Docker stops it.
- Uploads that were never finished and sessions that have expired are cleaned up on their own.
- The release app only talks to `https://` addresses.
- The app's own data is left out of Android's backups: on a new phone you sign in again, and your library
  is on your server.
- Self-hosting guides (install, configuration, backups, optimisation, architecture) and a demo data
  script, `scripts/seed.sh`.
