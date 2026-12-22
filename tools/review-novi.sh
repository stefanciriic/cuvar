#!/usr/bin/env bash
# Start of a new task: old .review files go to .review/arhiva/<time>/ and an empty zadatak.md is made.
# Usage: tools/review-novi.sh "Short task title"
set -uo pipefail
cd "$(dirname "$0")/.."
mkdir -p .review/nalazi
if ls .review/*.md .review/nalazi/*.md >/dev/null 2>&1; then
  a=".review/arhiva/$(date +%Y-%m-%d-%H%M%S)"; mkdir -p "$a"
  mv .review/*.md "$a"/ 2>/dev/null; [ -n "$(ls .review/nalazi)" ] && mv .review/nalazi "$a"/ && mkdir -p .review/nalazi
  echo "Archived to $a"
fi
cat > .review/zadatak.md <<Z
# ${1:-Task}

What is done and why:

What the user should see after the change:

Limits (what is not touched):
Z
echo "Created .review/zadatak.md. Required reviewers show up after the change: tools/review-stanje.sh lists them."
