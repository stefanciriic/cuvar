#!/usr/bin/env bash
# The tester records that the change passed in the emulator. Run only by the tester-emulator agent.
# Needs .review/emulator.md with the line "Rezultat: prošlo" (passed) and a running device.
set -uo pipefail
cd "$(dirname "$0")/.."
. tools/oznake.sh
ima_uredjaj || { echo "REFUSED: adb sees no running emulator or phone."; exit 1; }
grep -qi '^Rezultat: *prošlo' .review/emulator.md 2>/dev/null ||
  { echo "REFUSED: .review/emulator.md has no line 'Rezultat: prošlo'."; exit 1; }
radno_stablo > "$(oznaka emulator)"
echo "Emulator: marker written for this code state."
