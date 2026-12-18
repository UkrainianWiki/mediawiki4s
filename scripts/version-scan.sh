#!/usr/bin/env bash
# The version scan's driver. Commands:
#   image   build the local MediaWiki 1.48 image (mediawiki4s-scan/mediawiki:1.48) from the
#           pinned commits of docker/mediawiki/scan/1.48/commits.env, unless it is already there
#           with the same commits
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IMAGE_DIR="$ROOT/docker/mediawiki/scan/1.48"
IMAGE=mediawiki4s-scan/mediawiki:1.48

image() {
  # shellcheck source=/dev/null
  . "$IMAGE_DIR/commits.env"
  local have_core have_vendor
  have_core="$(docker image inspect "$IMAGE" --format '{{index .Config.Labels "org.mediawiki4s.core-commit"}}' 2> /dev/null || true)"
  have_vendor="$(docker image inspect "$IMAGE" --format '{{index .Config.Labels "org.mediawiki4s.vendor-commit"}}' 2> /dev/null || true)"
  if [ "$have_core" = "$MEDIAWIKI_COMMIT" ] && [ "$have_vendor" = "$VENDOR_COMMIT" ]; then
    echo "version-scan: $IMAGE is present with the pinned commits"
    return 0
  fi
  docker build \
    --build-arg "MEDIAWIKI_COMMIT=$MEDIAWIKI_COMMIT" \
    --build-arg "VENDOR_COMMIT=$VENDOR_COMMIT" \
    -t "$IMAGE" "$IMAGE_DIR"
}

case "${1:-}" in
  image) image ;;
  *)
    echo "usage: scripts/version-scan.sh image" >&2
    exit 2
    ;;
esac
