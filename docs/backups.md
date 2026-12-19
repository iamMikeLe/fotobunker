# Backups

Back up the `library/` folder and the database. The `cache/` folder holds thumbnails and previews the
server can make again, so you can leave it out.

| What | Where | Backup |
| --- | --- | --- |
| Media files | `<data folder>/library/` | rsync or restic (files do not change after upload) |
| Database, SQLite | `<data folder>/fotobunker.db` | `fotobunker backup-db`, then copy the copy |
| Database, PostgreSQL | the `postgres-data` volume | `pg_dump` |
| Thumbnails and previews | `<data folder>/cache/` | Optional: the server makes them again |
| Settings | your `.env` | Keep a copy somewhere safe, outside the repository |

The database holds users, sessions, albums and the list of media. Without it the files in `library/` are
still there but the library is empty, so keep both from the same time.

Fotobunker stores the phone-sized copies only, not your originals. Keep the originals somewhere else
too.

## SQLite

Do not copy `fotobunker.db` while the server runs: SQLite may be in the middle of a write. Make a
consistent copy with the built-in command, which works while the server is running:

```sh
docker compose exec fotobunker mkdir -p /data/backups
docker compose exec fotobunker fotobunker backup-db /data/backups/2026-01-15.db
```

- The file name is yours. It must be a new file: the command refuses to overwrite one.
- Write it inside the data volume (the container cannot see other folders), in a folder that exists (the
  first command creates it). The filesystem must support hard links; local disks do.
- On the host the copy is at `./data/backups/2026-01-15.db` (or under `DATA_PATH`). Back up that folder
  together with `library/`.
- A failed backup leaves no partial file behind.

## PostgreSQL

```sh
docker compose -f docker-compose.postgres.yml exec -T postgres \
  pg_dump -U fotobunker fotobunker > backups/fotobunker-2026-01-15.sql
```

`fotobunker backup-db` refuses to run against PostgreSQL and tells you to use `pg_dump`. The
`backups/` folder here is on the host, next to `data/`; create it first (`mkdir -p backups`).

## rsync

Copy the data folder and the database copies to another disk or machine. Files in `library/` never change
after upload, so rsync only sends new ones:

```sh
rsync -a --exclude 'fotobunker.db*' --exclude '/cache/' ./data/ backup-host:/backups/fotobunker/data/
rsync -a ./backups/ backup-host:/backups/fotobunker/backups/   # PostgreSQL dumps; skip with SQLite
```

`fotobunker.db*` is excluded because the live SQLite file is not safe to copy, and `cache/` because it can
be rebuilt. The copy from `backup-db` sits in `data/backups/` and goes along with the first line. The PostgreSQL dumps are in
`./backups`, which the second line copies. Without `--delete`, files you remove from the
library stay in the backup.

## restic

```sh
export RESTIC_REPOSITORY=/mnt/backup/fotobunker-restic   # or sftp:backup-host:/restic, s3:..., and so on
export RESTIC_PASSWORD_FILE=/root/restic-password
restic init                                               # once
restic backup ./data ./backups --exclude 'fotobunker.db' --exclude 'fotobunker.db-*' --exclude 'data/cache'
restic forget --keep-daily 7 --keep-weekly 4 --keep-monthly 12 --prune
```

Run `backup-db` (or `pg_dump`) first in the same script, so the backup holds a database copy from the
same time as the files.

## A schedule

A nightly script, run by cron or a systemd timer, keeps this simple:

```sh
#!/bin/sh
set -eu
cd /srv/fotobunker
# SQLite shown; for PostgreSQL use pg_dump into ./backups as above
docker compose exec -T fotobunker mkdir -p /data/backups
docker compose exec -T fotobunker fotobunker backup-db "/data/backups/$(date +%F).db"
docker compose exec -T fotobunker find /data/backups -name '*.db' -mtime +14 -delete
# then rsync or restic as above
```

## Restore

1. Stop the server: `docker compose down` (with `-f docker-compose.postgres.yml` for PostgreSQL).
   The `-f docker-compose.postgres.yml` option goes on every `docker compose` command for a PostgreSQL
   install, here and in the steps below.
2. Put the `library/` folder back into the data folder. Without `cache/` the server makes the thumbnails
   and previews again the first time the app asks for them; the app shows them a few seconds later.
3. Restore the database:
   - SQLite: copy the backup to `<data folder>/fotobunker.db` (remove any `fotobunker.db-wal` and
     `fotobunker.db-shm` next to it).
   - PostgreSQL: the database must be empty. To start clean, remove the volume with
     `docker compose -f docker-compose.postgres.yml down -v` (this deletes the old database in the `postgres-data` volume and leaves `./data` alone), then start
     only the database with `docker compose -f docker-compose.postgres.yml up -d --wait postgres`; a new
     volume creates an empty `fotobunker` database, and `--wait` returns when it is ready. Load the dump:
     `docker compose -f docker-compose.postgres.yml exec -T postgres psql -U fotobunker fotobunker < backups/fotobunker-2026-01-15.sql`.
4. Check that the data folder is owned by user 1000: `sudo chown -R 1000:1000 data`.
5. Start the server: `docker compose up -d` (with `-f docker-compose.postgres.yml` for PostgreSQL).
   Migrations run on start.
6. Sign in from the app and open the library.

Try a restore on a spare machine before you need it.

## Removed users and old backups

An admin can remove a user. They stay in a bin for 30 days and are then deleted for good, with their
photos, albums and files on disk. The removal date is in the database, so a restored backup brings it
back too.

**Warning:** the server deletes every user who was removed more than 30 days ago as soon as it starts,
in the first minutes. If you restore a backup and its database holds a user removed more than 30 days
before the day you start the server, that user and their files are deleted at that start, even though
the backup was taken while they were still in the bin. To keep them, do not start the restored server
as it is: restore a database from before the removal, or set the server's clock back first. Setting the clock back does not help once the deletion has started: a backup taken after that point is missing parts of the user's library, and the user can no longer be restored. A backup
taken while a user was in the bin keeps them with their files, and they can be restored in the app until
30 days after the removal.
