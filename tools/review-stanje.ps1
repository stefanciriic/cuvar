# Windows: same as tools/review-stanje.sh (runs it through Git Bash, which Claude Code uses anyway).
& bash (Join-Path $PSScriptRoot 'review-stanje.sh') @args
exit $LASTEXITCODE
