# Configuration

The server reads its settings from environment variables. With the compose files, put them in `.env`
(start from `.env.example`). A wrong or missing value stops the server at start with a message that names
the variable.

| Variable | Required | Default | What it does |
| --- | --- | --- | --- |
| `PUBLIC_URL` | Yes | none | The address people and the app use to reach the server, for example `https://photos.example.com`. Must start with `http://` or `https://` and has no username, password, query or fragment. A trailing slash is removed. |
| `ADMIN_USERNAME` | First start only | `admin` in the compose files | Name of the first admin. Lowercase letters, digits, dots, underscores and hyphens, starting with a letter or digit. |
| `ADMIN_PASSWORD` | First start only | none | Password of the first admin: at least 12 characters, and not the example value `change-me`. Kept exactly as written, spaces included. |
| `TRUST_PROXY` | No | not set (nobody is trusted) | Which proxies' `X-Forwarded-For` header to believe. See below. |
| `DATA_DIR` | No | `/data` | Folder for the library, the cache and the SQLite file. The Docker image sets `/data`. |
| `DATABASE_URL` | No | `<DATA_DIR>/fotobunker.db` | A `postgres://` URL for PostgreSQL, or the path of the SQLite file. |
| `HOST` | No | `0.0.0.0` | Address the server listens on inside the container. |
| `PORT` | No | `3000` | Port the server listens on, 1 to 65535. |
| `UPLOAD_LIMIT_BYTES` | No | `4294967296` (4 GiB) | The largest file one upload may have, in bytes. The server reads and checks it today; the upload route (FB-10) applies it. |
| `DATA_PATH` | No | `./data` | Compose only, not read by the server: the host folder mounted at `/data`. |
| `POSTGRES_PASSWORD` | Postgres compose only | none | Compose only, not read by the server: the password of the `postgres` container, used in `DATABASE_URL`. |

## First admin

When the database has no users, the server creates the admin from `ADMIN_USERNAME` and `ADMIN_PASSWORD`.
Both must be set, or the server refuses to start. After the first user exists, both are ignored: change
passwords and add users through the API (the admin creates every account; there is no sign-up).

## `TRUST_PROXY`

Behind a reverse proxy, every request comes from the proxy's address. Sign-in limits (per address and
per username) would then count all visitors as one. Set `TRUST_PROXY` to the proxy's address so the
server reads the visitor's address from `X-Forwarded-For`.

- A comma-separated list of IP addresses, CIDR ranges, or the words `loopback`, `linklocal` and
  `uniquelocal`: `TRUST_PROXY=172.18.0.0/16` or `TRUST_PROXY=203.0.113.10,loopback`.
- `true` and a hop count such as `1` are refused: they would trust any client.
- Use the proxy's exact address or the Docker network range. `uniquelocal` trusts every private address,
  which is wrong when the port is also reachable from your LAN, or with Docker Desktop, rootless Docker or
  Podman, where the proxy appears as a private address.
- Only set it when the server's port is reachable through the proxy alone. The compose files bind the port
  to `127.0.0.1` for that reason.
- With no proxy in front, leave it unset.

## Choosing the database

SQLite is the default and needs nothing: the file is `fotobunker.db` in the data folder. For PostgreSQL,
set `DATABASE_URL=postgres://user:password@host:5432/database` (or use `docker-compose.postgres.yml`,
see [install.md](install.md)). The server runs its database migrations on every start. Switching an
existing install between SQLite and PostgreSQL is not supported.

## The data folder

```text
/data
  library/<username>/<yyyy>/<mm>/<yyyymmdd>_<hhmmss>_<media id>.<ext>   media files
  cache/<media id>/                                                      thumbnails and previews
  fotobunker.db                                                          SQLite only
```

The server builds paths from user names, ids and dates, never from file names the client sends. The date
in the path is the date the photo was taken, in the zone it was taken in. The container runs as user
1000, so the folder must be writable by that user.
