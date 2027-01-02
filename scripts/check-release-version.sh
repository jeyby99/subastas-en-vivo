#!/usr/bin/env bash
# Checks the version that release-version.sh works out (GPW-114, GPW-203), in a repository made for the test.
#
#   bash scripts/check-release-version.sh
#
# Each case has thousands of titles after the one that decides. In QA, on 2027-01-01, a list that long gave
# 1.1.1 instead of 1.2.0: grep stopped at the first match, and the command that was still writing failed.
set -euo pipefail

script="$(cd "$(dirname "$0")" && pwd)/release-version.sh"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
unset GITHUB_OUTPUT

cd "$work"
git init -q .
git config user.name check
git config user.email check@example.com
git config commit.gpgsign false
git commit -q --allow-empty -m "chore(GPW-1): start"
git tag v1.1.0
start=$(git rev-parse HEAD)

# More than 64 KB, which is what a pipe keeps.
many=$(for i in $(seq 4000); do echo "docs(GPW-$i): write one more page"; done)
failed=0

# check <name> <expected version> <first lines of the message>
check() {
  local result
  git checkout -q --detach "$start"
  printf '%s\n%s\n' "$3" "$many" | git commit -q --allow-empty -F -
  result=$(bash "$script" qa 7 2>&1 | grep '^full=\|Broken pipe' | tr '\n' ' ')
  if [ "$result" = "full=$2-qa.7 " ]; then
    echo "ok: $1 gives $2"
  else
    echo "::error::$1: expected full=$2-qa.7, got $result"
    failed=1
  fi
}

check "a new feature" 1.2.0 "feat(GPW-2): add something"
check "a breaking change in a title" 2.0.0 "feat(GPW-2)!: change something"
check "a breaking change in the text" 2.0.0 $'fix(GPW-2): change something\n\nBREAKING CHANGE: the old way is gone\n'
check "only fixes and documents" 1.1.1 "fix(GPW-2): correct something"

exit "$failed"
