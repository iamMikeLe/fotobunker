# Demo data

`scripts/seed.sh` fills a running server with two demo users, generated pictures and an album, through
the real sign-in, upload and album API. The pictures are drawn when the script runs; no personal files
are used. It is meant for a development server and for taking screenshots.

Start a server against a temporary data folder, then run the script in another terminal:

```sh
ADMIN_USERNAME=admin ADMIN_PASSWORD=demo-admin-password-1 PUBLIC_URL=http://localhost:3000 \
  npm --prefix server run dev
```

```sh
SEED_ADMIN_USERNAME=admin SEED_ADMIN_PASSWORD=demo-admin-password-1 scripts/seed.sh
```

It creates the users `ana` and `ben` (password `demo-password-1234` on a local server), uploads 18 pictures for each, spread over
a few months, and puts six of them in an album named "Weekend away". Run it again and nothing is
duplicated: existing users are kept, the server recognises pictures it already has, and the album is reused.

| Setting | Default | What it does |
| --- | --- | --- |
| `SEED_SERVER_URL` | `http://localhost:3000` | The server to fill |
| `SEED_ADMIN_USERNAME`, `SEED_ADMIN_PASSWORD` | `ADMIN_USERNAME`, `ADMIN_PASSWORD` | The admin that creates the users |
| `SEED_DEMO_PASSWORD` | `demo-password-1234` on a local server; none otherwise | Password of the demo users, at least 12 characters. Required with `--allow-remote` |
| `--allow-remote` | off | Needed when `SEED_SERVER_URL` is not `localhost`, `127.0.0.1` or `::1` |

The "saved by optimising" figures in the app are invented: the script reports every original as three
times the size of the picture it uploads.

The script refuses to run against any other address unless you pass `--allow-remote`, and then it has no built-in
password: it stops with a message until you set `SEED_DEMO_PASSWORD`. Never use it on a
server that holds your real library.

To sign in from the Android emulator, use `http://10.0.2.2:<port>` as the server address (debug builds
allow plain HTTP for that address).
