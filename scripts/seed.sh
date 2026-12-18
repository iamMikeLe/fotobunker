#!/usr/bin/env bash
# Fills a local server with demo users, generated pictures and an album. See docs/seed.md.
set -euo pipefail
cd "$(dirname "$0")/.."
exec npm --prefix server run --silent seed -- "$@"
