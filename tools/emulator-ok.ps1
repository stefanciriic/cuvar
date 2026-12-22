# Windows: same as tools/emulator-ok.sh (runs it through Git Bash, which Claude Code uses anyway).
& bash (Join-Path $PSScriptRoot 'emulator-ok.sh') @args
exit $LASTEXITCODE
