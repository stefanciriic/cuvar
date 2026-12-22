# Shared by check, review and emulator (loaded with "source", not run on its own).
# Marker = the working tree that passed a step. Only code paths are compared, so editing a .md
# file does not invalidate markers, but changing one line of code does.
KOD="app tests build.gradle settings.gradle gradle.properties gradle"

# The working tree, including new files (the real index is not touched).
radno_stablo() {
  local idx; idx=$(mktemp)
  cp "$(git rev-parse --git-path index)" "$idx" 2>/dev/null
  GIT_INDEX_FILE="$idx" git add -A . >/dev/null 2>&1
  GIT_INDEX_FILE="$idx" git write-tree 2>/dev/null
  rm -f "$idx"
}
oznaka() { git rev-parse --git-path "cuvar-$1-ok"; }
# Whether two trees have the same code.
isti_kod() { [ -n "$1" ] && [ -n "$2" ] && git diff --quiet "$1" "$2" -- $KOD 2>/dev/null; }

# Who must review the current code change (against HEAD). Output: names, one per line;
# "tester-emulator" means the change also needs an emulator check (if a device is running).
obim_pregleda() {
  { git diff --name-only HEAD -- $KOD; git ls-files -o --exclude-standard -- $KOD; } 2>/dev/null | sort -u |
  while read -r f; do
    j=app/src/main/java/com/cuvar/app
    case "$f" in
      $j/GuardService.java|$j/guard/*)
        printf '%s\n' pregled-pravila pregled-bezbednosti pregled-stabilnosti pregled-prikaza tester-emulator ;;
      $j/web/*|$j/unlock/*)
        printf '%s\n' pregled-pravila pregled-bezbednosti pregled-stabilnosti pregled-prikaza ;;
      $j/rules/*|$j/data/*)
        printf '%s\n' pregled-pravila pregled-bezbednosti ;;
      $j/ui/*|$j/*Activity.java)
        printf '%s\n' pregled-prikaza pregled-stabilnosti tester-emulator ;;
      $j/i18n/*|app/src/main/assets/en.tsv)
        printf '%s\n' pregled-prikaza pregled-stabilnosti ;;
      tests/*)
        printf '%s\n' pregled-pravila ;;
      *)  # manifest, gradle, the rest: not sure, so all four
        printf '%s\n' pregled-pravila pregled-bezbednosti pregled-stabilnosti pregled-prikaza ;;
    esac
  done | sort -u
}

# A running emulator or phone (adb may not be on PATH in Git Bash).
ima_uredjaj() {
  local adb
  for adb in adb "${ANDROID_HOME:-}/platform-tools/adb" "${ANDROID_SDK_ROOT:-}/platform-tools/adb" \
             "${LOCALAPPDATA:-}/Android/Sdk/platform-tools/adb.exe"; do
    if command -v "$adb" >/dev/null 2>&1 || [ -x "$adb" ]; then
      "$adb" devices 2>/dev/null | grep -q $'\tdevice$' && return 0
      return 1
    fi
  done
  return 1
}

# Findings not yet resolved (any reviewer).
otvoreni_nalazi() { grep -il '^Status: *otvoreno' .review/nalazi/*.md 2>/dev/null; }

# What is still missing before the current code may be committed. Output: one line per missing
# step, empty = all good. A "warning: ..." line does not block (no emulator running).
sta_fali() {
  local tree t ko p ok obim
  tree=$(radno_stablo)
  obim=$(obim_pregleda)
  [ -z "$obim" ] && return 0
  [ -n "$(otvoreni_nalazi)" ] && echo "findings: open findings in .review/nalazi/ (fix them or reject with a reason)"
  for p in $(echo "$obim" | grep -v tester-emulator); do
    ok=0
    while read -r t ko; do [ "$ko" = "$p" ] && isti_kod "$t" "$tree" && ok=1; done < <(cat "$(oznaka review)" 2>/dev/null)
    [ $ok = 1 ] || echo "review: $p has not approved this code state"
  done
  isti_kod "$(cat "$(oznaka check)" 2>/dev/null)" "$tree" || echo "check: tools/check.sh has not passed on this code state"
  if echo "$obim" | grep -q tester-emulator; then
    if ima_uredjaj; then
      isti_kod "$(cat "$(oznaka emulator)" 2>/dev/null)" "$tree" || echo "emulator: tester-emulator has not confirmed this state (tools/emulator-ok.sh)"
    else
      echo "warning: the change touches GuardService/guard/ui/screens and no emulator is running. Say in the final message that it was not checked in the emulator."
    fi
  fi
}
