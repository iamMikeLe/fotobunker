#!/usr/bin/env bash
# Prints the CHANGELOG.md section for a tag: release-notes.sh v1.2.3 prints the text under
# "## [1.2.3]" up to the next "## " heading. Fails when the section is missing or empty.
set -euo pipefail
cd "$(dirname "$0")/.."

tag="${1:?usage: release-notes.sh <tag, for example v1.2.3>}"
version="${tag#v}"

notes="$(awk -v heading="## [${version}]" '
  index($0, heading) == 1 { inside = 1; next }
  inside && /^## / { exit }
  inside { print }
' CHANGELOG.md)"

if [ -z "$(printf '%s' "$notes" | tr -d '[:space:]')" ]; then
  echo "CHANGELOG.md has no notes under \"## [${version}]\"" >&2
  exit 1
fi
printf '%s\n' "$notes"
