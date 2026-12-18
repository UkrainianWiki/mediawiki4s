#!/usr/bin/env bash
# The version scan's driver. Commands:
#   image   build the local MediaWiki 1.48 image (mediawiki4s-scan/mediawiki:1.48) from the
#           pinned commits of docker/mediawiki/scan/1.48/commits.env, unless it is already there
#           with the same commits
#   request [{version}…]
#           the request layer of each version given (every version of ALL_VERSIONS when none is),
#           one at a time on a fresh scan container (scripts/mediawiki-container.sh --scan): the
#           container's setup findings and image, the tolerant paraminfo crawl, its diff with
#           snapshots/core and what the typed bindings send, and the probe of those requests,
#           into target/version-scan/{version}/. A version whose up fails gets up-failed.txt (the
#           last 40 lines of up's stderr, without the image pull's progress) and the run goes on
#           with the next one. It refuses to start while the scan's compose project has a
#           container left from an earlier run, and takes down only the containers its own up
#           started. Anonymous: no env is evaluated. Exits 1 when any version failed.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
IMAGE_DIR="$ROOT/docker/mediawiki/scan/1.48"
IMAGE=mediawiki4s-scan/mediawiki:1.48

# The minor versions of the request layer, and those of the response layer.
ALL_VERSIONS=(1.27 1.28 1.29 1.30 1.31 1.32 1.33 1.34 1.35 1.36 1.37 1.38 1.39 1.40 1.41 1.42
  1.43 1.44 1.45 1.46 1.47 1.48)
# shellcheck disable=SC2034 # read by the response layer's command
RESPONSE_VERSIONS=(1.27 1.31 1.35 1.39 1.43 1.47 1.48)

CONTAINER=scripts/mediawiki-container.sh
# The status of the container script's --scan up refused over a leftover project (nothing started).
UP_LEFTOVER=3
SCAN_PROJECT=mediawiki4s-version-scan
OUTPUT="$ROOT/target/version-scan"
# How much of a failed up's stderr is kept in up-failed.txt.
UP_FAILED_LINES=40
# A line of compose's pull progress: an image layer's short id, then its step.
PULL_PROGRESS='^ [0-9a-f]{12} '
# The request layer's files of a version, removed before the version runs again.
REQUEST_FILES=(paraminfo up-failed.txt setup-findings.tsv image.txt request-diff.json
  request-probe.json)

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

# The image of a version, as mediawiki-container.sh --version picks it.
image_of() {
  if [ "$1" = 1.48 ]; then echo "$IMAGE"; else echo "mediawiki:$1"; fi
}

# Whether a version is one of ALL_VERSIONS.
known_version() {
  local v
  for v in "${ALL_VERSIONS[@]}"; do
    if [ "$v" = "$1" ]; then return 0; fi
  done
  return 1
}

# Stops the whole invocation while the scan's project has a container: one left by an earlier
# run (perhaps kept for inspection) is never removed here, and an up over it would be refused. A
# project that cannot be listed stops it too.
refuse_leftover() {
  local ids
  if ! ids="$(docker compose -p "$SCAN_PROJECT" -f docker/mediawiki/compose.yml --profile more ps -a -q)"; then
    echo "version-scan: cannot list the containers of the scan project $SCAN_PROJECT" >&2
    exit 1
  fi
  if [ -n "$ids" ]; then
    echo "version-scan: a scan container is left from an earlier run: run $CONTAINER --scan down" >&2
    exit 1
  fi
}

# Set while a scan container this invocation started may be up; the trap takes it down.
STARTED=""
# A down that fails stops the invocation: the next up would be refused over what it left.
down_started() {
  if [ -n "$STARTED" ]; then
    STARTED=""
    if ! "$CONTAINER" --scan down; then
      echo "version-scan: $CONTAINER --scan down failed; run it again before the next scan" >&2
      exit 1
    fi
  fi
}

# The image's name, id and digests, and for 1.48 the pinned commits it was built from.
image_facts() {
  local name="$1"
  echo "image=$name"
  docker image inspect "$name" --format 'id={{.Id}}
digests={{join .RepoDigests " "}}'
  if [ "$name" = "$IMAGE" ]; then
    grep -E '^(MEDIAWIKI_COMMIT|VENDOR_COMMIT|PINNED)=' "$IMAGE_DIR/commits.env"
  fi
}

# One version: up, the findings and the image, the crawl, the diff and the probe, down. Returns
# 1 when a step failed; the outputs say which. It runs as the condition of an if, where errexit is
# off, so each step checks its own status.
request_version() {
  local v="$1" out="$OUTPUT/$1" err url status=0 up_status=0
  local f
  # Every earlier version was taken down; check again before anything of this version is removed.
  refuse_leftover
  for f in "${REQUEST_FILES[@]}"; do rm -rf "${out:?}/$f"; done
  mkdir -p "$out"
  err="$(mktemp)"
  echo "version-scan: $v: up"
  STARTED=1
  # up's stdout goes on to ours; its stderr is shown and kept for up-failed.txt.
  { "$CONTAINER" --scan up --version "$v" 2>&1 1>&3 3>&- | tee "$err" >&2; } 3>&1 ||
    up_status=$?
  if [ "$up_status" -eq "$UP_LEFTOVER" ]; then
    # A container appeared after the check: up started nothing, so nothing is taken down or
    # recorded, and the run stops.
    STARTED=""
    rm -f "$err"
    echo "version-scan: $v: up refused a leftover scan container; the run stops" >&2
    exit 1
  fi
  if [ "$up_status" -ne 0 ]; then
    # The pull's progress, a line per image layer and step, would fill the kept lines.
    { grep -Ev "$PULL_PROGRESS" "$err" || true; } | tail -n "$UP_FAILED_LINES" > "$out/up-failed.txt"
    rm -f "$err"
    echo "version-scan: $v: up failed, see target/version-scan/$v/up-failed.txt" >&2
    down_started
    return 1
  fi
  rm -f "$err"
  if ! "$CONTAINER" --scan findings > "$out/setup-findings.tsv" ||
    ! image_facts "$(image_of "$v")" > "$out/image.txt" ||
    ! url="$("$CONTAINER" --scan url)"; then
    echo "version-scan: $v: the findings, the image or the endpoint could not be read" >&2
    down_started
    return 1
  fi
  # The crawl and the probe take the endpoint as their argument: neither reads
  # MEDIAWIKI4S_CONTAINER_URL, which after the container's env names the everyday wiki.
  if ! sbt "codegen/run scan-crawl $v $url" "codegen/run scan-diff $v" \
    "core/Test/runMain ua.org.wikimedia.mediawiki4s.oracle.scan.ProbeRequests $v $url"; then
    echo "version-scan: $v: the crawl, the diff or the probe failed" >&2
    status=1
  fi
  down_started
  return "$status"
}

request() {
  local versions=("$@") v failed=()
  if [ "${#versions[@]}" -eq 0 ]; then versions=("${ALL_VERSIONS[@]}"); fi
  for v in "${versions[@]}"; do
    if ! known_version "$v"; then
      echo "version-scan: $v is not a version of the scan (1.27 to 1.48)" >&2
      exit 2
    fi
  done
  refuse_leftover
  trap down_started EXIT
  trap 'exit 130' INT
  trap 'exit 143' TERM
  sbt Test/compile codegen/compile \
    "core/Test/runMain ua.org.wikimedia.mediawiki4s.oracle.scan.ExportBindingRequests"
  for v in "${versions[@]}"; do
    if [ "$v" = 1.48 ]; then
      image
      break
    fi
  done
  for v in "${versions[@]}"; do
    if ! request_version "$v"; then failed+=("$v"); fi
  done
  if [ "${#failed[@]}" -gt 0 ]; then
    echo "version-scan: failed: ${failed[*]}" >&2
    exit 1
  fi
}

usage() {
  echo "usage: scripts/version-scan.sh image | request [{version}…]" >&2
  exit 2
}

case "${1:-}" in
  image)
    if [ "$#" -ne 1 ]; then usage; fi
    image
    ;;
  request)
    shift
    request "$@"
    ;;
  *) usage ;;
esac
