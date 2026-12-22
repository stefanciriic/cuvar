#!/usr/bin/env bash
# Overview for the main agent: who must review the change and what is still missing to commit.
cd "$(dirname "$0")/.."
. tools/oznake.sh
obim=$(obim_pregleda)
[ -z "$obim" ] && { echo "No code changes: the commit needs no review."; exit 0; }
echo "Required for this change: $(echo $obim)"
sve=$(sta_fali)
echo "$sve" | grep '^warning:'
fali=$(echo "$sve" | grep -v '^warning:' | grep .)
[ -z "$fali" ] && { echo "All ready to commit."; exit 0; }
echo "Missing:"; echo "$fali" | sed 's/^/  - /'; exit 1
