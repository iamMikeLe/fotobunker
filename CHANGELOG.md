# Changelog

All notable changes to Fotobunker. The format follows [Keep a Changelog](https://keepachangelog.com),
and versions follow [semantic versioning](https://semver.org). A release's notes are its section here;
the release workflow publishes that section with the APK.

## [Unreleased]

First version in progress. Nothing has been released yet.

### Added
- Server for your own photo and video library: runs in Docker with SQLite or Postgres, sign-in with
  an admin who creates the users, and a quick start with Docker Compose.
- Resumable uploads that survive a bad connection, skip files already on the server, and keep the
  photo's date and metadata.
- Thumbnails for photos and poster frames for videos, including HDR videos.
- Admin tools to add and remove users and see how much storage each person uses.
- Optimisation presets with a default chosen by the admin.
- Android app with sign-in and a light, dark and sand theme. It does not use Google Play Services.
- Demo data script (`scripts/seed.sh`) and a README with screenshots and a quick start.
- Self-hosting guides: install, configuration, backups, presets and architecture.
- Database backup command: `fotobunker backup-db`.
- Server image: 851 MB on amd64 and 801 MB on arm64 (uncompressed), down from 1.14 GB.
