#!/usr/bin/env bash
# Release version of Live Auctions (GPW-114): MAJOR.MINOR.PATCH, worked out from the
# pull request titles merged since the last PROD release tag (vX.Y.Z). See docs/ci-cd/README.md#versioning.
#
#   MAJOR  a breaking change: a title with "!" before the colon, e.g. "feat(GPW-1)!: ..."
#   MINOR  new features: at least one "feat(...)" title
#   PATCH  fixes and everything else: "fix", "docs", "chore", ...
#
# With no vX.Y.Z tag yet, the version is FIRST_VERSION (1.0.0).
#
# Usage: release-version.sh <prod|qa|dev> <run number> [release notes file]
#   prod  1.2.0                tag v1.2.0
#   qa    1.2.0-qa.<run>       tag v1.2.0-qa.<run> (pre-release)
#   dev   1.2.0-dev.<run>      no tag (pull requests, dev, manual runs)
#
# Prints key=value lines (also appended to $GITHUB_OUTPUT when it is set):
#   version, full, code (Android versionCode), tag, bump, previous.
set -euo pipefail

channel="${1:-dev}"
run_number="${2:-0}"
notes_file="${3:-}"
FIRST_VERSION="${FIRST_VERSION:-1.0.0}"

type_re='(feat|fix|docs|chore|refactor|test|ci|build|style|perf)'
title_re="^${type_re}(\\([^)]*\\))?!?: "

previous=$(git tag --list 'v*' | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -n 1 || true)

if [ -z "$previous" ]; then
  version="$FIRST_VERSION"
  range="HEAD"
  bump="first"
else
  range="$previous..HEAD"
  IFS=. read -r major minor patch <<<"${previous#v}"
  messages=$(git log --format='%B' "$range")
  titles=$(printf '%s\n' "$messages" | grep -E "$title_re" || true)
  # grep -q stops at the first match. With a pipe, printf then fails and pipefail says that there was no match
  # (GPW-203: 1.1.1 instead of 1.2.0), so the text goes in with <<<.
  if [ -z "$(git rev-list "$range")" ]; then
    bump="none"
  elif grep -Eq "^${type_re}(\\([^)]*\\))?!: " <<<"$titles" \
    || grep -q '^BREAKING CHANGE:' <<<"$messages"; then
    bump="major"; major=$((major + 1)); minor=0; patch=0
  elif grep -Eq '^feat(\([^)]*\))?: ' <<<"$titles"; then
    bump="minor"; minor=$((minor + 1)); patch=0
  else
    bump="patch"; patch=$((patch + 1))
  fi
  version="$major.$minor.$patch"
fi

IFS=. read -r major minor patch <<<"$version"
if [ "$minor" -ge 1000 ] || [ "$patch" -ge 1000 ]; then
  echo "::error::MINOR and PATCH must stay below 1000 to fit the Android versionCode." >&2
  exit 1
fi
code=$((major * 1000000 + minor * 1000 + patch))

case "$channel" in
  prod) full="$version"; tag="v$version" ;;
  qa)   full="$version-qa.$run_number"; tag="v$full" ;;
  *)    full="$version-dev.$run_number"; tag="" ;;
esac

if [ -n "$notes_file" ]; then
  # Pull request titles from the merge commits, without the promotion pull requests.
  changes=$(git log --merges --format='%b' "$range" | grep -E "$title_re" | grep -Ev ': promote ' | awk '!seen[$0]++' || true)
  section() {
    local heading="$1" pattern="$2" lines
    lines=$(printf '%s\n' "$changes" | grep -E "$pattern" || true)
    if [ -n "$lines" ]; then
      printf '\n### %s\n\n' "$heading"
      printf '%s\n' "$lines" | sed 's/^/- /'
    fi
  }
  {
    echo "Version $full. Changes since ${previous:-the start of the project}:"
    section "Breaking changes" "^${type_re}(\\([^)]*\\))?!: "
    section "New features" '^feat(\([^)]*\))?: '
    section "Fixes" '^fix(\([^)]*\))?: '
    section "Other changes" '^(docs|chore|refactor|test|ci|build|style|perf)(\([^)]*\))?: '
  } > "$notes_file"
fi

result=$(printf 'version=%s\nfull=%s\ncode=%s\ntag=%s\nbump=%s\nprevious=%s\n' \
  "$version" "$full" "$code" "$tag" "$bump" "$previous")
printf '%s\n' "$result"
if [ -n "${GITHUB_OUTPUT:-}" ]; then
  printf '%s\n' "$result" >> "$GITHUB_OUTPUT"
fi
