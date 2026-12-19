# Build context is the server/ folder: docker build -t fotobunker-server server

# Compiler tools are only here in case a native module has no prebuilt binary for this platform
# node:24-bookworm-slim, pinned by digest (the multi-platform index) so the scanned base is the built
# base; bump it on purpose, here and in the runtime-files stage.
FROM node:24-bookworm-slim@sha256:115c0283a4266dd3efe6c0cd3841738842d8fd66fb8b4fd2eebbaee2ff7d27b8 AS build-base
RUN apt-get update \
    && apt-get install -y --no-install-recommends python3 make g++ \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY package.json package-lock.json ./

FROM build-base AS production-dependencies
RUN npm ci --omit=dev

FROM build-base AS build
RUN npm ci
COPY tsconfig.json tsconfig.build.json ./
COPY src ./src
RUN npm run build

# A static ffmpeg and ffprobe (with zscale for HDR tone mapping) instead of Debian's ffmpeg package,
# whose dependencies make the image far larger. Pinned by digest; bump it on purpose. Version 8 is needed
# for HEIC and AVIF thumbnails: older ffmpeg returns one 512 px tile of a tiled photo. CI checks it.
FROM mwader/static-ffmpeg:8.0@sha256:415a41fa3167b890b9703d20bd0f00bf1e9dab8a4b6c27fef1445b2bf5f1ab4a AS ffmpeg

# node:24-bookworm-slim, same digest as above
FROM node:24-bookworm-slim@sha256:115c0283a4266dd3efe6c0cd3841738842d8fd66fb8b4fd2eebbaee2ff7d27b8 AS runtime-files
# The server only runs `node`: drop npm, npx, corepack and yarn (npm bundles a tar library the release
# scan flags), and install the Debian security fixes newer than the base image.
RUN rm -rf /usr/local/lib/node_modules /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack \
        /usr/local/bin/yarn /usr/local/bin/yarnpkg /opt/yarn-* \
    && apt-get update \
    && apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/*
COPY --from=ffmpeg /ffmpeg /ffprobe /usr/local/bin/
WORKDIR /app
COPY package.json ./
COPY --from=production-dependencies /app/node_modules ./node_modules
COPY --from=build /app/dist ./dist
# `docker compose exec fotobunker fotobunker backup-db /data/backup.db`
RUN printf '#!/bin/sh\nexec node /app/dist/cli.js "$@"\n' > /usr/local/bin/fotobunker \
    && chmod +x /usr/local/bin/fotobunker \
    && mkdir /data \
    && chown node:node /data

# One layer with the final files. Deleting npm in a layer above the base image's layers would not make
# the image smaller, so the image is the flattened result instead.
FROM scratch AS runtime
COPY --from=runtime-files / /
ENV PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
    NODE_ENV=production \
    DATA_DIR=/data \
    PORT=3000
WORKDIR /app
USER node
ENTRYPOINT ["docker-entrypoint.sh"]
VOLUME /data
EXPOSE 3000
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
    CMD node -e "fetch('http://127.0.0.1:' + process.env.PORT + '/api/v1/health').then((response) => process.exit(response.ok ? 0 : 1), () => process.exit(1))"
CMD ["node", "dist/main.js"]
