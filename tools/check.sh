#!/usr/bin/env bash
# Pre-commit check: tests as in CI, then a debug build. Prints only errors and a short result.
# Usage: tools/check.sh [--no-build]
set -uo pipefail
cd "$(dirname "$0")/.."
. tools/oznake.sh
# Marker for the pre-commit/push hook: the code tree that passed the check.
mark_ok() { radno_stablo > "$(oznaka check)"; }
out="${TMPDIR:-/tmp}/cuvar-check"
rm -rf "$out" && mkdir -p "$out"

if ! javac -nowarn --release 11 -encoding UTF-8 -d "$out" $(grep -v '^#' tests/sources.txt) tests/com/cuvar/app/*Test.java 2>"$out/javac.log"; then
  grep -E 'error|\^' "$out/javac.log" | head -30
  echo "FAILED: test compilation"; exit 1
fi
for t in tests/com/cuvar/app/*Test.java; do
  n=$(basename "$t" .java)
  if ! java -Dfile.encoding=UTF-8 -cp "$out" "com.cuvar.app.$n" >"$out/$n.log" 2>&1; then
    tail -15 "$out/$n.log"; echo "FAILED: $n"; exit 1
  fi
done
missing=$(grep -c 'Missing English translation' "$out/LangTest.log" || true)
echo "Tests: OK (texts missing an English translation: $missing)"

[ "${1:-}" = "--no-build" ] && exit 0
if [ -z "${ANDROID_HOME:-}${ANDROID_SDK_ROOT:-}" ] && [ ! -f local.properties ]; then
  echo "Build skipped: no Android SDK (ANDROID_HOME). CI will check it after the push."
  mark_ok; exit 0
fi
if ! ./gradlew -q --console=plain assembleDebug >"$out/gradle.log" 2>&1; then
  grep -E 'error:|e: |What went wrong|FAILURE|Lint found' -A3 "$out/gradle.log" | head -40
  echo "FAILED: Gradle build (full log: $out/gradle.log)"; exit 1
fi
mark_ok
echo "Build: OK (app/build/outputs/apk/debug/)"
