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
#   response [{version}…]
#           the response layer of each version given (every version of RESPONSE_VERSIONS when
#           none is), one at a time on a fresh scan container as request does (its setup
#           findings, image and up-failed.txt alike), after recording the version's paraminfo
#           crawl when target/version-scan/{version}/paraminfo/scan.json is missing: the
#           response oracle's reporting mode (ScanOracle) into
#           target/version-scan/{version}/response.json and response-oracle/. The container's
#           env, which holds its passwords, is evaluated in a subshell around that one sbt only,
#           and never printed or saved. Exits 1 when any version failed.
#   report [{date}]
#           the dated report from what target/version-scan/ holds (sbt "codegen/run scan-report
#           {date}", today when no date is given): docs/version-scan/{date}-report.md, and each
#           version's setup findings and layers' JSON copied to docs/version-scan/{date}/{version}/
#           (never paraminfo/ or response-oracle/). It needs 1.43's request layer, the control,
#           and docs/version-scan/census.md, which is kept by hand. Sends no request.
#   shapes  the comparison of the response shapes across versions (sbt "codegen/run scan-shapes"),
#           from what target/version-scan/ holds. Takes no argument (exit 2 with any).
#   all [{version}…]
#           request, then response (of the versions given, those of the response layer; every
#           version of each layer when none is given), then report, then shapes. 1.43, the
#           control, is always included. Each layer runs as its own invocation, so a failed
#           version or layer does not stop the next; exits 1 when any failed.
set -euo pipefail
# The scan's wiki is one wiki: the everyday setup's count of wikis is not passed on.
unset MEDIAWIKI4S_CONTAINER_WIKIS

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
IMAGE_DIR="$ROOT/docker/mediawiki/scan/1.48"
IMAGE=mediawiki4s-scan/mediawiki:1.48

# The minor versions of the request layer, and those of the response layer: the report's
# ScanReport.RequestVersions and ResponseVersions, which ScanReportSpec checks they equal.
ALL_VERSIONS=(1.27 1.28 1.29 1.30 1.31 1.32 1.33 1.34 1.35 1.36 1.37 1.38 1.39 1.40 1.41 1.42
  1.43 1.44 1.45 1.46 1.47 1.48)
RESPONSE_VERSIONS=(1.27 1.31 1.35 1.39 1.43 1.47 1.48)

CONTAINER=scripts/mediawiki-container.sh
# The container script's statuses that mean its up started nothing: a usage error, and a refusal
# before compose's up ran (a leftover container, a project it cannot list, the 1.48 image missing).
UP_USAGE=2
UP_NOT_STARTED=3
SCAN_PROJECT=mediawiki4s-version-scan
OUTPUT="$ROOT/target/version-scan"
# How much of a failed up's stderr is kept in up-failed.txt.
UP_FAILED_LINES=40
# A line of compose's pull progress: an image layer's short id, then its step.
PULL_PROGRESS='^ [0-9a-f]{12} '
# The request layer's files of a version, removed before the version runs again.
REQUEST_FILES=(paraminfo up-failed.txt setup-findings.tsv image.txt request-diff.json
  request-probe.json)
# The response layer's files of a version, removed before the version runs again.
RESPONSE_FILES=(response.json response-oracle up-failed.txt)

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

# Whether a version (the first argument) is one of the others.
one_of() {
  local v wanted="$1"
  shift
  for v in "$@"; do
    if [ "$v" = "$wanted" ]; then return 0; fi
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

# Starts a version's scan container and records its setup findings and image; sets URL to its
# endpoint. Returns 1 when up failed (up-failed.txt written, the container taken down) or the
# findings, the image or the endpoint could not be read (taken down). It runs inside the condition
# of an if, where errexit is off, so each step checks its own status.
URL=""
start_version() {
  local v="$1" out="$OUTPUT/$1" err up_status=0
  err="$(mktemp)"
  echo "version-scan: $v: up"
  STARTED=1
  # up's stdout goes on to ours; its stderr is shown and kept for up-failed.txt.
  { "$CONTAINER" --scan up --version "$v" 2>&1 1>&3 3>&- | tee "$err" >&2; } 3>&1 ||
    up_status=$?
  if [ "$up_status" -eq "$UP_NOT_STARTED" ] || [ "$up_status" -eq "$UP_USAGE" ]; then
    # Up started nothing (a container that appeared after the check, a project it cannot list,
    # the image missing, or a usage error), so nothing is taken down or recorded, and the run
    # stops: what refused it is above.
    STARTED=""
    rm -f "$err"
    echo "version-scan: $v: up refused to start (status $up_status, see above); the run stops" >&2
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
    ! URL="$("$CONTAINER" --scan url)"; then
    echo "version-scan: $v: the findings, the image or the endpoint could not be read" >&2
    down_started
    return 1
  fi
}

# Removes a version's earlier files of one layer (the names after the version) once no leftover
# container is in the way, and makes its folder.
clear_version() {
  local out="$OUTPUT/$1" f
  shift
  # Every earlier version was taken down; check again before anything of this version is removed.
  refuse_leftover
  for f in "$@"; do rm -rf "${out:?}/$f"; done
  mkdir -p "$out"
}

# One version of the request layer: up, the findings and the image, the crawl, the diff and the
# probe, down. Returns 1 when a step failed; the outputs say which. It runs as the condition of an
# if, where errexit is off, so each step checks its own status.
request_version() {
  local v="$1" status=0
  clear_version "$v" "${REQUEST_FILES[@]}"
  start_version "$v" || return 1
  # The crawl and the probe take the endpoint as their argument: neither reads
  # MEDIAWIKI4S_CONTAINER_URL, which after the container's env names the everyday wiki.
  if ! sbt "codegen/run scan-crawl $v $URL" "codegen/run scan-diff $v" \
    "core/Test/runMain ua.org.wikimedia.mediawiki4s.oracle.scan.ProbeRequests $v $URL"; then
    echo "version-scan: $v: the crawl, the diff or the probe failed" >&2
    status=1
  fi
  down_started
  return "$status"
}

# One version of the response layer: up, the findings and the image, the oracle's reporting
# mode, down. The container's env is evaluated only inside the subshell that runs sbt; a failed
# env stops that subshell before sbt starts. Runs as the condition of an if, as request_version.
response_version() {
  local v="$1" status=0
  clear_version "$v" "${RESPONSE_FILES[@]}"
  start_version "$v" || return 1
  # The oracle asks the version's newer prop values from its paraminfo crawl: record it when
  # missing, before the env with the passwords is evaluated. It needs no credentials.
  if [ ! -f "$OUTPUT/$v/paraminfo/scan.json" ] && ! sbt "codegen/run scan-crawl $v $URL"; then
    echo "version-scan: $v: the crawl failed; the oracle asks 1.43's prop values only" >&2
  fi
  if ! (
    scan_env="$("$CONTAINER" --scan env)" || exit 1
    eval "$scan_env" || exit 1
    unset scan_env
    MEDIAWIKI4S_SCAN_VERSION="$v" sbt \
      "core/Test/runMain ua.org.wikimedia.mediawiki4s.oracle.scan.ScanOracle $URL"
  ); then
    echo "version-scan: $v: the env or the oracle's reporting mode failed" >&2
    status=1
  fi
  down_started
  return "$status"
}

# Checks each version against the layer's list (exit 2 for one outside it), then refuses a
# leftover and sets the traps; the versions to run are in VERSIONS.
VERSIONS=()
prepare() {
  local layer="$1" v
  shift
  local -n known="$1"
  shift
  VERSIONS=("$@")
  if [ "${#VERSIONS[@]}" -eq 0 ]; then VERSIONS=("${known[@]}"); fi
  for v in "${VERSIONS[@]}"; do
    if ! one_of "$v" "${known[@]}"; then
      echo "version-scan: $v is not a version of the $layer layer (${known[*]})" >&2
      exit 2
    fi
  done
  refuse_leftover
  trap down_started EXIT
  trap 'exit 130' INT
  trap 'exit 143' TERM
}

# Builds the 1.48 image when VERSIONS holds 1.48.
image_if_needed() {
  local v
  for v in "${VERSIONS[@]}"; do
    if [ "$v" = 1.48 ]; then
      image
      return 0
    fi
  done
}

request() {
  local v failed=()
  prepare request ALL_VERSIONS "$@"
  sbt Test/compile codegen/compile \
    "core/Test/runMain ua.org.wikimedia.mediawiki4s.oracle.scan.ExportBindingRequests"
  image_if_needed
  for v in "${VERSIONS[@]}"; do
    if ! request_version "$v"; then failed+=("$v"); fi
  done
  if [ "${#failed[@]}" -gt 0 ]; then
    echo "version-scan: failed: ${failed[*]}" >&2
    exit 1
  fi
}

response() {
  local v failed=()
  prepare response RESPONSE_VERSIONS "$@"
  sbt Test/compile
  image_if_needed
  for v in "${VERSIONS[@]}"; do
    if ! response_version "$v"; then failed+=("$v"); fi
  done
  if [ "${#failed[@]}" -gt 0 ]; then
    echo "version-scan: failed: ${failed[*]}" >&2
    exit 1
  fi
}

# A report's date, as scan-report reads it.
DATE_PATTERN='^[0-9]{4}-[0-9]{2}-[0-9]{2}$'

report() {
  if [ "$#" -gt 1 ]; then usage; fi
  if [ "$#" -eq 1 ]; then
    if ! [[ "$1" =~ $DATE_PATTERN ]]; then
      echo "version-scan: not a date (yyyy-mm-dd): $1" >&2
      exit 2
    fi
    sbt "codegen/run scan-report $1"
  else
    sbt "codegen/run scan-report"
  fi
}

shapes() {
  if [ "$#" -ne 0 ]; then usage; fi
  sbt "codegen/run scan-shapes"
}

all() {
  local v status=0 self="$ROOT/scripts/version-scan.sh"
  local request_versions=("$@") response_versions=()
  for v in "${request_versions[@]}"; do
    if ! one_of "$v" "${ALL_VERSIONS[@]}"; then
      echo "version-scan: $v is not a version of the scan (${ALL_VERSIONS[*]})" >&2
      exit 2
    fi
  done
  if [ "${#request_versions[@]}" -eq 0 ]; then
    request_versions=("${ALL_VERSIONS[@]}")
  elif ! one_of 1.43 "${request_versions[@]}"; then
    # The control: the report rates every version against 1.43's probe.
    request_versions+=(1.43)
  fi
  for v in "${request_versions[@]}"; do
    if one_of "$v" "${RESPONSE_VERSIONS[@]}"; then response_versions+=("$v"); fi
  done
  # Each layer is an invocation of its own, with its own errexit, traps and leftover check.
  "$self" request "${request_versions[@]}" || status=1
  "$self" response "${response_versions[@]}" || status=1
  "$self" report || status=1
  "$self" shapes || status=1
  if [ "$status" -ne 0 ]; then
    echo "version-scan: all: a layer or the report failed; see above" >&2
  fi
  exit "$status"
}

usage() {
  echo "usage: scripts/version-scan.sh image | request [{version}…] | response [{version}…]" \
    "| report [{date}] | shapes | all [{version}…]" >&2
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
  response)
    shift
    response "$@"
    ;;
  report)
    shift
    report "$@"
    ;;
  shapes)
    shift
    shapes "$@"
    ;;
  all)
    shift
    all "$@"
    ;;
  *) usage ;;
esac
