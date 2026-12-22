# Windows: same as tools/review-novi.sh (runs it through Git Bash, which Claude Code uses anyway).
& bash (Join-Path $PSScriptRoot 'review-novi.sh') @args
exit $LASTEXITCODE
