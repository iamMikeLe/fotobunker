# Configuration

The server reads its settings from environment variables. With the compose files, put them in `.env`
(start from `.env.example`). A wrong or missing value stops the server at start with a message that names
the variable.

The compose files pass only some variables to the container: `PUBLIC_URL`, `ADMIN_USERNAME`,
`ADMIN_PASSWORD`, `TRUST_PROXY` and `LOG_LEVEL`, plus `DATABASE_URL` in the PostgreSQL file. Any other variable in
the table (`UPLOAD_LIMIT_BYTES`, `HOST`, `PORT`, `DATA_DIR`, and so on) is not read from `.env`: add it
under `environment:` of the `fotobunker` service in the compose file. Changing `PORT` also means changing
the port mapping and the proxy.

| Variable | Required | Default | What it does |
| --- | --- | --- | --- |
| `PUBLIC_URL` | Yes | none | The address people and the app use to reach the server, for example `https://photos.example.com`. Must start with `http://` or `https://` and has no username, password, query or fragment. A trailing slash is removed. |
| `ADMIN_USERNAME` | With `ADMIN_PASSWORD`, on every start | `admin` in the compose files | Name of the first admin. The server lowercases it. Lowercase letters, digits, dots, underscores and hyphens, starting with a letter or digit and not ending in a dot, at most 64 characters. |
| `ADMIN_PASSWORD` | With `ADMIN_USERNAME`, on every start | none | Password of the first admin. Kept exactly as written, spaces included. The length (12 to 1024 characters) and the refusal of `change-me` are checked on the first start only. |
| `TRUST_PROXY` | No | not set (nobody is trusted) | Which proxies' `X-Forwarded-For` header to believe. See below. |
| `DATA_DIR` | No | `/data` | Folder for the library, the cache and the SQLite file. The Docker image sets `/data`. |
| `DATABASE_URL` | No | `<DATA_DIR>/fotobunker.db` | A `postgres://` or `postgresql://` URL for PostgreSQL, or the path of the SQLite file. |
| `HOST` | No | `0.0.0.0` | Address the server listens on inside the container. |
| `PORT` | No | `3000` | Port the server listens on, 1 to 65535. |
| `UPLOAD_LIMIT_BYTES` | No | `4294967296` (4 GiB) | The largest file one upload may have, in bytes. An upload that declares a larger size is refused with 413 when it is created, before any data is sent. A photo is also limited to 200 MiB, whatever this is set to. |
| `LOG_LEVEL` | No | `info` | How much the server writes to its log, which you read with `docker compose logs fotobunker`: `fatal`, `error`, `warn`, `info`, `debug`, `trace` or `silent`. Errors are logged with their message, code and stack. Requests are not logged at any level, and passwords, tokens, request bodies and query values are never part of a log line. A storage or connection error can still show the path of a library file or the host of the database, so look through a log before you share it. |
| `DATA_PATH` | No | `./data` | Compose only, not read by the server: the host folder mounted at `/data`. |
| `POSTGRES_PASSWORD` | Postgres compose only | none | Compose only, not read by the server: the password of the `postgres` container, used in `DATABASE_URL`. Letters, digits and `-` `_` `.` `~` only, see below. |

## First admin

When the database has no users, the server creates the admin from `ADMIN_USERNAME` and
`ADMIN_PASSWORD`. Both must be set, or the server refuses to start. On that first start it also checks
that the password has at least 12 characters and is not `change-me`.

On every later start the account is not touched, but the server still checks that the two variables are
set together and that the username is valid, and the compose files require `ADMIN_PASSWORD`. So keep both
in `.env`. Changing them later does not change the account: add users and reset passwords through the
API. The admin creates every account; there is no sign-up.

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
- **Caddy or nginx on the host.** Requests reach the container through Docker's port forwarding, so the
  server sees the gateway of the compose project's network, not `127.0.0.1`. Find it with
  `docker network ls` (the network is named `<folder>_default`, for example `fotobunker_default`), then
  `docker network inspect fotobunker_default`: use its `Gateway` (for example `TRUST_PROXY=172.18.0.1`),
  or its `Subnet`.
- **Traefik or another proxy container on a shared network.** Use the shared network's `Subnet` from
  `docker network inspect proxy`. To be narrower, give the proxy a fixed address (`ipv4_address` under
  its network in the compose file) or put it alone on a dedicated network with the server, and trust only
  that address or range.
- Only set it when the server's port is reachable through the proxy alone. The compose files bind the port
  to `127.0.0.1` for that reason.
- With no proxy in front, leave it unset.

## Choosing the database

SQLite is the default and needs nothing: the file is `fotobunker.db` in the data folder. For PostgreSQL,
set `DATABASE_URL=postgres://user:password@host:5432/database` (or use `docker-compose.postgres.yml`,
see [install.md](install.md)). The server runs its database migrations on every start. Switching an
existing install between SQLite and PostgreSQL is not supported.

**The password in `docker-compose.postgres.yml`.** The compose file puts `POSTGRES_PASSWORD` straight into
the database address (`postgres://fotobunker:<password>@postgres:5432/fotobunker`), so a character that
means something in an address breaks the connection: `/`, `@`, `#`, `?` and `:`, and `%`, which starts an
escape. In `.env`, `$`, quotes, spaces and a `#` after a space also change the value. Use letters, digits
and `-` `_` `.` `~`. This command makes a 48-character password that works as it is:

```sh
openssl rand -hex 24
```

Set it before the first start. The postgres container takes the password only when it creates its volume,
so changing `.env` later does not change it: change it in the database too (`ALTER USER`), or remove the
volume if there is nothing in it yet.

The PostgreSQL connection pool has fixed limits, so a database that hangs does not hang the server too:

- A request waits at most 10 seconds for a connection to the database, then fails.
- A statement may run for at most 60 seconds, then PostgreSQL cancels it. Migrations are the exception:
  they run on their own connection with no limit, because they can take long on a large library.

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
