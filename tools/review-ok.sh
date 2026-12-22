#!/usr/bin/env bash
# A reviewer records approval of the current code state. Run only by a pregled-* agent
# (the hook in .claude/settings.json refuses the implementer and the main agent).
# Usage: tools/review-ok.sh <pregled-pravila|pregled-bezbednosti|pregled-stabilnosti|pregled-prikaza>
set -uo pipefail
cd "$(dirname "$0")/.."
. tools/oznake.sh
ime="${1:-}"
case "$ime" in
  pregled-pravila|pregled-bezbednosti|pregled-stabilnosti|pregled-prikaza) ;;
  *) echo "Usage: tools/review-ok.sh <reviewer name>"; exit 1 ;;
esac
[ -f .review/zadatak.md ] || { echo "REFUSED: no .review/zadatak.md (the main agent writes it before the review)."; exit 1; }
[ -f ".review/nalazi/$ime.md" ] || { echo "REFUSED: no .review/nalazi/$ime.md. Write the findings or the line 'Nema nalaza.' and retry."; exit 1; }
otv=$(otvoreni_nalazi)
if [ -n "$otv" ]; then
  echo "REFUSED: there are open findings in:"; echo "$otv" | sed 's/^/  /'
  echo "Every finding must be 'ispravljeno' (fixed) or 'odbijeno' (rejected, with a reason) before approval."; exit 1
fi
tree=$(radno_stablo)
f=$(oznaka review)
# Nobody approves their own change: if this reviewer made the last code change,
# someone else has to approve it first.
log=$(git rev-parse --git-path cuvar-izmene.log)
poslednji=$(tail -1 "$log" 2>/dev/null | cut -d' ' -f1)
if [ "$poslednji" = "$ime" ]; then
  drugi=0
  while read -r t ko; do
    [ "$ko" != "$ime" ] && isti_kod "$t" "$tree" && drugi=1
  done < <(cat "$f" 2>/dev/null)
  if [ $drugi = 0 ]; then
    echo "REFUSED: $ime made the last code change. Another reviewer has to review and approve it first."; exit 1
  fi
fi
echo "$tree $ime" >> "$f"
echo "Approved: $ime for tree ${tree:0:10}."
nedostaje=""
for p in $(obim_pregleda | grep -v tester-emulator); do
  ok=0
  while read -r t ko; do [ "$ko" = "$p" ] && isti_kod "$t" "$tree" && ok=1; done < "$f"
  [ $ok = 1 ] || nedostaje="$nedostaje $p"
done
[ -n "$nedostaje" ] && echo "Still needs approval:$nedostaje" || echo "All required reviewers approved this state."
exit 0
