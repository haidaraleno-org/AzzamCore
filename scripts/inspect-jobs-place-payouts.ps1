# Changed: scan live/generated Jobs job YAMLs for accidental placement charges without modifying any server configuration.
$ErrorActionPreference = "Stop"
$jobsDir = Join-Path (Split-Path -Parent $PSScriptRoot) "..\plugins\Jobs"
if (-not (Test-Path -LiteralPath $jobsDir -PathType Container)) {
    throw "Jobs directory not found at $jobsDir. Run this script from a test server copy containing plugins/Jobs."
}

$findings = @()
Get-ChildItem -LiteralPath $jobsDir -File -Filter "*.yml" | ForEach-Object {
    $lines = Get-Content -LiteralPath $_.FullName
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -match '^(\s*)Place\s*:') {
            $indent = $Matches[1].Length
            for ($j = $i + 1; $j -lt $lines.Count; $j++) {
                if ($lines[$j] -match '^(\s*)[^#\s][^:]*\s*:') {
                    if ($Matches[1].Length -le $indent) { break }
                }
                if ($lines[$j] -match '^\s*income\s*:\s*(-[0-9]+(?:\.[0-9]+)?)\b') {
                    $findings += [pscustomobject]@{ File = $_.Name; Line = $j + 1; Income = $Matches[1]; Text = $lines[$j].Trim() }
                }
            }
        }
    }
}

if ($findings.Count -eq 0) {
    Write-Host "No negative Place income entries were found in the generated Jobs YAML files." -ForegroundColor Green
} else {
    Write-Host "Negative Place actions can charge money when players place blocks. Review these entries:" -ForegroundColor Yellow
    $findings | Format-Table -AutoSize
    Write-Host "Set only unintended Place income values to 0.0 in the matching generated job files. This script is read-only."
}
