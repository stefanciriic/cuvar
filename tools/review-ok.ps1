# Windows: same as tools/review-ok.sh (runs it through Git Bash, which Claude Code uses anyway).
& bash (Join-Path $PSScriptRoot 'review-ok.sh') @args
exit $LASTEXITCODE
