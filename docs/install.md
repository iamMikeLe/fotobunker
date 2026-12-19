# Install

Fotobunker runs as one Docker container with one data folder, behind your own HTTPS proxy. The Android
app needs an `https://` address in the release build, so set up the proxy before you sign in from the
phone.

You need Docker with the compose plugin, a domain name (the examples use `photos.example.com`) pointing
at your server, and ports 80 and 443 open for the proxy. Give the server at least 2 GB of free memory:
large HEIC and AVIF photos need up to about 1.5 GB to make their thumbnails
(see [optimisation.md](optimisation.md#heic-and-avif-photos)).

## 1. Get the files

```sh
git clone https://github.com/iamMikeLe/fotobunker.git
cd fotobunker
cp .env.example .env
```

Edit `.env`:

- `PUBLIC_URL` - your public address, for example `https://photos.example.com`
- `ADMIN_USERNAME` and `ADMIN_PASSWORD` - the first admin. The password needs 12 to 1024 characters, and
  `change-me` is refused.
- `TRUST_PROXY` - see [configuration.md](configuration.md#trust_proxy) once the proxy runs.

Every variable is in [configuration.md](configuration.md). Never commit `.env`.

## 2. Start the server

The server runs as user 1000, so give it the data folder first:

```sh
mkdir -p data && sudo chown 1000:1000 data
```

Until the image is published, build it from this checkout under the name the compose files use. Skip this
step once the image is published:

```sh
docker build -t ghcr.io/iammikele/fotobunker-server:latest server
```

Then start, with **SQLite** (the default, one file, nothing else to run):

```sh
docker compose up -d
```

or **PostgreSQL** (a second container; set `POSTGRES_PASSWORD` in `.env`):

```sh
docker compose -f docker-compose.postgres.yml up -d
```

The library and cache stay in `./data` in both cases; with PostgreSQL the database lives in the
`postgres-data` volume. Choose once: moving an existing install between the two is not supported.

Check that it runs:

```sh
curl http://127.0.0.1:3000/api/v1/health
docker compose logs fotobunker
```

The port is published on `127.0.0.1` only, so the proxy on the same machine can reach it and nothing
else can. To reach it from another machine, put the proxy there and change the port binding on purpose.

To update, get the new version and restart; migrations run on start. Until the image is published, that
means `git pull`, the `docker build` command above, then `docker compose up -d` (add
`-f docker-compose.postgres.yml` for PostgreSQL). Once it is published:

```sh
docker compose pull && docker compose up -d
```

## 3. Put HTTPS in front

The Caddy and nginx examples run on the host and send `photos.example.com` to `127.0.0.1:3000`. The
Traefik example runs in a container and reaches the server as `fotobunker:3000` over a shared Docker
network. All three are written for the uploads
(tus, `/api/v1/uploads`): a video can be several gigabytes, sent in many `POST`, `HEAD` and `PATCH`
requests that carry `Tus-Resumable`, `Upload-Offset`, `Upload-Length` and `Upload-Metadata` headers.
Your proxy must:

- allow `POST`, `HEAD` and `PATCH` (and `OPTIONS`), and pass the `Upload-*` and `Tus-Resumable` headers
  and the `Location` response header unchanged;
- not limit the request body, or set a limit above the biggest file (the server's own limit is
  `UPLOAD_LIMIT_BYTES`, 4 GiB by default);
- not buffer request bodies to disk before passing them on, so the upload reaches the server as it
  arrives;
- allow long reads and writes: on mobile data a chunk can take minutes.

When the last chunk of a file arrives the server checks its size, type and SHA-256 and files it before it
answers, so the answer to the last chunk of a large file can take a while. The read timeouts below cover
this. Unfinished uploads are removed 24 hours after they were created. An upload that arrived in full but
could not be completed is removed 24 hours after its last byte. A phone that asks for a removed upload
gets 404 or 410 and starts the upload again.

Each example gets a certificate for you (Caddy and Traefik) or leaves it to certbot (nginx). Set
`TRUST_PROXY` to the proxy's address as the container sees it, see
[configuration.md](configuration.md#trust_proxy) for how to find it.

### Caddy

Caddy gets and renews the certificate on its own. Caddy has no request body limit, no
read or write timeout, and passes all methods and headers by default. A `Caddyfile`:

```caddyfile
photos.example.com {
	reverse_proxy 127.0.0.1:3000 {
		# Pass bytes on as they arrive, without waiting for a full response
		flush_interval -1
	}
}
```

Run it with `caddy run --config Caddyfile`, or in a container next to the server.

### nginx

The `http` block's defaults would limit uploads to 1 MB and buffer them to disk. Put this in
`/etc/nginx/conf.d/fotobunker.conf`, with a certificate from certbot or your own:

```nginx
server {
    listen 443 ssl;
    http2 on;   # needs nginx 1.25.1 or newer; on older versions use "listen 443 ssl http2;" instead
    server_name photos.example.com;

    ssl_certificate     /etc/letsencrypt/live/photos.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/photos.example.com/privkey.pem;

    # No limit on the request body (tus chunks and whole files)
    client_max_body_size 0;

    location / {
        proxy_pass http://127.0.0.1:3000;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;

        # Send uploads on as they arrive, and do not hold responses back
        proxy_request_buffering off;
        proxy_buffering off;

        proxy_connect_timeout 60s;
        proxy_send_timeout 30m;
        proxy_read_timeout 30m;
    }
}

server {
    listen 80;
    server_name photos.example.com;
    return 301 https://$host$request_uri;
}
```

nginx passes `Upload-*` and `Tus-Resumable` headers and every method by default. Test with
`sudo nginx -t`, then reload.

### Traefik

Traefik needs its own timeouts raised: its entry point stops reading a request after 60 seconds by
default, which cuts off a long upload. It has no request body limit unless you add the `buffering`
middleware, so do not add that one. Static configuration, `traefik.yml`:

```yaml
entryPoints:
  web:
    address: ":80"
    http:
      redirections:
        entryPoint:
          to: websecure
          scheme: https
  websecure:
    address: ":443"
    transport:
      respondingTimeouts:
        readTimeout: 0s # no limit on reading a request, so large uploads finish
        writeTimeout: 0s
        idleTimeout: 180s
certificatesResolvers:
  letsencrypt:
    acme:
      email: you@example.com
      storage: /letsencrypt/acme.json
      httpChallenge:
        entryPoint: web
providers:
  file:
    filename: /etc/traefik/dynamic.yml
```

Traefik reaches the server over a Docker network that both share, so the server needs no published port.
Create the network once:

```sh
docker network create proxy
```

Add it to the Fotobunker compose file, and remove the `ports:` entry of the `fotobunker` service:

```yaml
services:
  fotobunker:
    networks:
      - default
      - proxy
networks:
  proxy:
    external: true
```

Run Traefik from its own compose file on the same network, with the two config files, the certificate
folder and ports 80 and 443:

```yaml
services:
  traefik:
    image: traefik:v3
    restart: unless-stopped
    ports:
      - "80:80"
      - "443:443"
    volumes:
      - ./traefik.yml:/etc/traefik/traefik.yml:ro
      - ./dynamic.yml:/etc/traefik/dynamic.yml:ro
      - ./letsencrypt:/letsencrypt
    networks:
      - proxy
networks:
  proxy:
    external: true
```

Dynamic configuration, `dynamic.yml`:

```yaml
http:
  routers:
    fotobunker:
      rule: Host(`photos.example.com`)
      entryPoints:
        - websecure
      service: fotobunker
      tls:
        certResolver: letsencrypt
  services:
    fotobunker:
      loadBalancer:
        servers:
          - url: http://fotobunker:3000
```

With no published port, the `127.0.0.1` health check in step 2 no longer works: use
`docker compose exec fotobunker node -e "fetch('http://127.0.0.1:3000/api/v1/health').then(r=>console.log(r.status))"`.
Set `TRUST_PROXY` to the `proxy` network's range, or narrower, see
[configuration.md](configuration.md#trust_proxy).

## 4. Sign in

Open `https://photos.example.com/api/v1/health`: it answers with the server's status. In the app, enter
the same address and the admin's username and password. The admin creates the other users; there is no
sign-up.

## Troubleshooting

- The server exits at start: `docker compose logs fotobunker` names the variable that is wrong.
- "Cannot write to DATA_DIR": run `sudo chown 1000:1000 data`.
- Sign-in answers 429 for everyone: the proxy's address is used for every visitor. Set `TRUST_PROXY`.
- Uploads stop at a fixed size or time: a proxy limit or timeout from the list above is still active.
