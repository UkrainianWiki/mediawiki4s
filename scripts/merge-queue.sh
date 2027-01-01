#!/usr/bin/env bash
# Merges approved pull requests one after another, in one queue for all worktrees of this computer.
#   scripts/merge-queue.sh {number}...
# `main` takes only branches that are up to date, so a branch that is brought up to date before its
# turn runs its checks for nothing. Here a branch waits until no other is being merged; then `main`
# is merged into it, it is pushed, and when its checks pass it lands with a squash. Run it from any
# worktree, in the background, and only for pull requests that the owner has approved by number.
# It needs a clean worktree of the pull request's branch, and stops at a conflict, a failed check, an
# open review thread or a push by somebody else. The slow build for Apple silicon is not waited for.
# It needs `flock`, so Linux. CONTRIBUTING.md, "Pull requests".
set -uo pipefail
[ $# -gt 0 ] || { sed -n '2,3p' "$0" >&2; exit 2; }
command -v flock >/dev/null || { echo "flock is needed (util-linux)" >&2; exit 2; }
for number in "$@"; do [[ "$number" =~ ^[0-9]+$ ]] || { echo "not a number: $number" >&2; exit 2; }; done

place="${XDG_CACHE_HOME:-$HOME/.cache}/mediawiki4s/merge-queue"
mkdir -p "$place"
# How often `main` may move on while a pull request is checked, and the seconds between two looks.
rounds=4
pause=60

say() { echo "$(date '+%F %H:%M') $*" | tee -a "$place/log"; }
stop() { say "STOP $*"; exit 1; }
view() { gh pr view "$1" --json "$2" --jq "$3" 2>/dev/null; }

open_threads() {
  gh api graphql -F owner='{owner}' -F name='{repo}' -F number="$1" -f query='
    query($owner: String!, $name: String!, $number: Int!) {
      repository(owner: $owner, name: $name) {
        pullRequest(number: $number) { reviewThreads(first: 100) { nodes { isResolved } } }
      }
    }' --jq '[.data.repository.pullRequest.reviewThreads.nodes[] | select(.isResolved | not)] | length' \
    2>/dev/null
}

# The worktree that has the branch checked out.
worktree_of() {
  git worktree list --porcelain |
    awk -v branch="branch refs/heads/$1" '/^worktree /{at = substr($0, 10)} $0 == branch{print at}'
}

# Waits for the checks of `head`: 0 when the pull request has landed, 1 when `main` has moved on.
land() {
  local number=$1 head=$2 state merge at threads checks
  while sleep "$pause"; do
    read -r state merge at < <(view "$number" state,mergeStateStatus,headRefOid \
      '[.state, .mergeStateStatus, .headRefOid] | join(" ")') || continue
    [ "$state" = OPEN ] || stop "#$number is $state"
    [ "$at" = "$head" ] || stop "#$number has a push from elsewhere"
    # An answer without checks is no answer. The exit status tells pending and failed ones too.
    checks=$(gh pr checks "$number" 2>/dev/null | cut -f1,2)
    [ -n "$checks" ] || continue
    checks=$(grep -vi -e macos -e apple -e aarch64 <<<"$checks")
    [[ "$checks" == *$'\t'fail* ]] && stop "#$number has a failed check"
    case "$merge" in
      BEHIND) return 1 ;;
      DIRTY) stop "#$number has a conflict" ;;
      CLEAN | UNSTABLE | HAS_HOOKS | BLOCKED)
        threads=$(open_threads "$number") || continue
        [ "$threads" = 0 ] || stop "#$number has open review threads: $threads"
        [ "$merge" = BLOCKED ] && continue
        [[ "$checks" == *$'\t'pending* ]] && continue
        gh pr merge "$number" --squash --match-head-commit "$head" >/dev/null 2>&1
        [ "$(view "$number" state .state)" = MERGED ] && return 0
        ;;
    esac
  done
}

merge() {
  local number=$1 branch tree head round
  branch=$(view "$number" headRefName .headRefName)
  [ -n "$branch" ] || stop "#$number is not found"
  tree=$(worktree_of "$branch")
  [ -n "$tree" ] || stop "#$number has no worktree: check out $branch"
  cd "$tree" || stop "#$number: its worktree is gone"
  for ((round = 1; round <= rounds; round++)); do
    [ -z "$(git status --porcelain)" ] || stop "#$number has changes that are not committed"
    git fetch -q origin || stop "#$number: origin does not answer"
    if ! git merge -q --no-edit origin/main; then
      git merge --abort
      stop "#$number has a conflict with main"
    fi
    python3 -I scripts/check-private-strings.py --range origin/main..HEAD >/dev/null 2>&1 ||
      stop "#$number: the check of private strings fails"
    git push -q origin "HEAD:refs/heads/$branch" || stop "#$number is not pushed"
    head=$(git rev-parse HEAD)
    say "#$number is checked at ${head:0:9}"
    if land "$number" "$head"; then
      say "#$number has landed"
      return
    fi
    say "#$number is behind main again"
  done
  stop "#$number was behind main $rounds times"
}

exec 9>>"$place/lock"
if ! flock -n 9; then
  say "$* waits for its turn"
  flock 9 || stop "no lock on the queue"
fi
for number in "$@"; do merge "$number"; done
