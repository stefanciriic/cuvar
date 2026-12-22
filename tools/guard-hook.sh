#!/usr/bin/env bash
# Claude Code PreToolUse hook: mechanically enforces the rules from CLAUDE.md.
# Exit 2 = the tool does not run and the message goes to Claude. Enabled in .claude/settings.json.
input=$(cat)
cd "${CLAUDE_PROJECT_DIR:-.}" 2>/dev/null || exit 0
polje() { printf '%s' "$input" | grep -o "\"$1\" *: *\"[^\"]*\"" | head -1 | sed 's/.*"\([^"]*\)"$/\1/'; }
tool=$(polje tool_name)
# Name of the subagent that called the tool; empty = main agent.
agent=$(polje agent_type)
blokiraj() { echo "Blocked: $1" >&2; exit 2; }

case "$tool" in
  Edit|Write|MultiEdit|NotebookEdit)
    if printf '%s' "$input" | grep -q 'cuvar\.keystore'; then
      blokiraj "app/cuvar.keystore is not changed without Stefan agreeing explicitly (wrong key = the new version cannot install over the old one)."
    fi
    if printf '%s' "$input" | grep -q 'AndroidManifest\.xml' && printf '%s' "$input" | grep -q 'android\.permission\.INTERNET'; then
      blokiraj "Čuvar has no internet permission and must not get one (privacy, CLAUDE.md)."
    fi
    fajl=$(polje file_path | sed 's#\\\\#/#g')  # Windows: C:\\x -> C:/x
    case "$fajl" in
      */.git/*|.git/*) blokiraj "files in .git/ (check and review markers) are not written by hand." ;;
    esac
    # The orchestrator splits the work: code in app/ and tests/ is written by izvodjac (or a reviewer fixing a finding).
    if [ "$agent" = "orkestrator" ]; then
      case "$fajl" in
        */app/*|app/*|*/tests/*|tests/*) blokiraj "orkestrator does not change code itself. Start the izvodjac agent (skill rad-sa-agentima)." ;;
      esac
    fi
    # Records who changed code, so a reviewer cannot approve their own fix (tools/review-ok.sh).
    case "$fajl" in
      */app/*|app/*|*/tests/*|tests/*|*build.gradle|*settings.gradle|*gradle.properties|*/gradle/*)
        echo "${agent:-glavni} ${fajl##*/}" >> "$(git rev-parse --git-path cuvar-izmene.log 2>/dev/null || echo /dev/null)" ;;
    esac
    ;;
  Bash)
    if printf '%s' "$input" | grep -q 'cuvar\.keystore' && printf '%s' "$input" | grep -Eq '(rm|mv|git rm|keytool|>) '; then
      blokiraj "app/cuvar.keystore is not deleted or changed without Stefan agreeing explicitly."
    fi
    # Only the scripts write markers, never a command directly.
    if printf '%s' "$input" | grep -Eq 'cuvar-(check|review|emulator)-ok|cuvar-izmene'; then
      blokiraj "markers in .git/ (cuvar-*-ok) are written only by tools/check.sh, tools/review-ok.sh and tools/emulator-ok.sh."
    fi
    if printf '%s' "$input" | grep -Eq 'git[^;&|]* (commit-tree|update-ref)'; then
      blokiraj "commit-tree/update-ref bypass the commit check. Use git commit."
    fi
    # Running the scripts (not mentioning them, e.g. git add tools/review-ok.sh).
    pokrece='(^|"|[;&|(] *|(bash|sh|powershell)( -File)? +)(\./)?tools/'
    if printf '%s' "$input" | grep -Eq "${pokrece}review-ok\."; then
      ime=$(printf '%s' "$input" | grep -o 'review-ok\.[a-z0-9]* *[a-z-]*' | head -1 | sed 's/.* //')
      case "$agent" in
        pregled-*) [ "$ime" = "$agent" ] || blokiraj "$agent can approve only in its own name (tools/review-ok.sh $agent)." ;;
        *) blokiraj "only a reviewer (pregled-*) approves a review, not ${agent:-the main agent}. Start the required reviewers." ;;
      esac
    fi
    if printf '%s' "$input" | grep -Eq "${pokrece}emulator-ok\." && [ "$agent" != "tester-emulator" ]; then
      blokiraj "the emulator marker is written only by the tester-emulator agent, after the scenario passes."
    fi

    # Commit: code is committed only after review, check and (if an emulator runs) the tester.
    # Also catches "git -C dir commit", "git -c x=y commit", -a, --amend, --no-verify.
    if printf '%s' "$input" | grep -Eq '(^|[^a-z-])git( +-[Cc] +[^ ]+| +--?[a-zA-Z][a-zA-Z-]*(=[^ ]+)?)* +commit( |"|$)'; then
      . tools/oznake.sh
      cmd=$(printf '%s' "$input" | grep -o 'commit[^;&|]*' | head -1)
      dira=0
      git diff --cached --quiet HEAD -- $KOD 2>/dev/null || dira=1
      if printf '%s' "$cmd" | grep -Eq ' (-[a-zA-Z]*a[a-zA-Z]*|--all)( |"|$)'; then svi=1; else svi=0; fi
      [ $svi = 1 ] && ! git diff --quiet -- $KOD 2>/dev/null && dira=1
      printf '%s' "$cmd" | grep -Eq ' (app/|tests/|gradle|build\.gradle|settings\.gradle)' && dira=1
      if [ $dira = 1 ]; then
        # The commit must hold exactly the reviewed state: all code changes are in it.
        if [ -n "$(git ls-files -o --exclude-standard -- $KOD)" ] || { [ $svi = 0 ] && ! git diff --quiet -- $KOD; }; then
          blokiraj "the commit must contain all code changes (the whole state was reviewed). git add app/tests/gradle or move unfinished work aside, then retry."
        fi
        sve=$(sta_fali)
        fali=$(printf '%s\n' "$sve" | grep -v '^warning:' | grep .)
        if [ -n "$fali" ]; then
          {
            echo "Blocked: code commit without a finished review. Missing:"
            printf '%s\n' "$fali" | sed 's/^/  - /'
            echo "In order: 1) tools/review-stanje.sh lists the required reviewers; 2) run them in parallel on git diff HEAD (findings only);"
            echo "3) fix one at a time, then review again until all approve the same state (at most 3 rounds);"
            echo "4) tools/check.sh (yourself, no agent); 5) if an emulator runs and it is needed: agent tester-emulator; 6) commit again."
            echo "Procedure: skill rad-sa-agentima."
          } >&2
          exit 2
        fi
        upoz=$(printf '%s\n' "$sve" | grep '^warning:' | sed 's/^warning: //')
        if [ -n "$upoz" ]; then
          # Does not block; the message goes to the user and the agent.
          printf '{"systemMessage":"%s","hookSpecificOutput":{"hookEventName":"PreToolUse","additionalContext":"%s"}}\n' "$upoz" "$upoz"
        fi
      fi
    fi

    if printf '%s' "$input" | grep -Eq 'git( -C [^ ]+)? push'; then
      paths="app tests build.gradle settings.gradle gradle.properties gradle"
      # A push with no code changes (docs, .claude, tools) makes no release: no check needed.
      if git rev-parse -q --verify origin/main >/dev/null && [ -z "$(git diff --name-only origin/main HEAD -- $paths)" ]; then exit 0; fi
      tree=$(cat "$(git rev-parse --git-path cuvar-check-ok)" 2>/dev/null)
      if [ -z "$tree" ] || ! git diff --quiet "$tree" HEAD -- $paths 2>/dev/null; then
        echo "Blocked: before pushing, run tools/check.sh (Windows: powershell ./tools/check.ps1) on this code. Every push to main is a new release." >&2; exit 2
      fi
    fi
    ;;
esac
exit 0
