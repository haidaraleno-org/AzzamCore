# Centralize console colors and audit result formatting for a readable developer-facing build report.
function Write-BuildAuditLine {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][AllowEmptyString()][string]$Text,
        [switch]$WarningContext
    )

    # Color only the leading status tag; diagnostic and suggestion text retain the terminal's normal foreground.
    $tagMatch = [regex]::Match($Text, '^(\s*)(\[(?:AUDIT )?(?:PASS|WARNING|SUGGESTION)\])')
    if (-not $tagMatch.Success) {
        Write-Host $Text
        return
    }

    $leadingWhitespace = $tagMatch.Groups[1].Value
    $tag = $tagMatch.Groups[2].Value
    $remainingText = $Text.Substring($tagMatch.Length)
    $tagColor = switch -Regex ($tag) {
        '^\[(?:AUDIT )?PASS\]$' { 'Green'; break }
        '^\[(?:AUDIT )?WARNING\]$' { 'Yellow'; break }
        default { $null }
    }

    if ($leadingWhitespace) { Write-Host -NoNewline $leadingWhitespace }
    if ($tagColor) { Write-Host -NoNewline $tag -ForegroundColor $tagColor }
    else { Write-Host -NoNewline $tag }
    Write-Host $remainingText
}

# Centralize advisory audit results so integration findings no longer control whether a compiled JAR is produced.
function Get-BuildAuditStatus {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][int]$ExitCode,
        [switch]$AuditOnly
    )

    if ($ExitCode -eq 0) { return 'Passed' }
    if ($AuditOnly) { return 'Warning' }
    return 'Failed'
}

# Optional plugins are detected by their installed JAR, not by stale config folders or committed sample fixtures.
function Test-OptionalPluginInstalled {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$PluginDirectory,
        [Parameter(Mandatory = $true)][string]$PluginName
    )

    if (-not (Test-Path -LiteralPath $PluginDirectory -PathType Container)) { return $false }
    $escapedName = [regex]::Escape($PluginName)
    $pluginJar = Get-ChildItem -LiteralPath $PluginDirectory -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Extension -ieq '.jar' -and $_.BaseName -match "^$escapedName(?:[-_].*)?$" } |
        Select-Object -First 1
    return ($null -ne $pluginJar)
}

function New-BuildAuditResult {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][ValidateSet('Passed', 'Warning', 'Skipped')][string]$Status,
        [int]$ExitCode = 0,
        [string]$Detail = ''
    )

    return [pscustomobject]@{
        Name = $Name
        Status = $Status
        ExitCode = $ExitCode
        Detail = $Detail
    }
}

function Invoke-BuildAuditCommand {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][string]$Command,
        [string[]]$Arguments = @()
    )

    # Retain native exit codes while routing pass and warning text through the colorized, non-terminating console writer.
    $LASTEXITCODE = 0
    $commandOutput = @()
    try {
        $commandOutput = @(& $Command @Arguments 2>&1)
        $commandExitCode = $LASTEXITCODE
    }
    catch {
        $commandExitCode = if ($LASTEXITCODE -ne 0) { $LASTEXITCODE } else { 1 }
        $commandOutput = @($_.Exception.Message)
    }

    # Only surface explicit pass/warning summaries; raw exceptions and implementation-level stack traces stay out of the routine build report.
    $insideWarningBlock = $false
    $hasDetailedWarning = $false
    foreach ($line in $commandOutput) {
        $lineText = [string]$line
        if ($lineText -match '^\s*\[AUDIT WARNING\]') {
            $insideWarningBlock = $true
            $hasDetailedWarning = $true
        }
        if ($insideWarningBlock) {
            Write-BuildAuditLine -Text $lineText -WarningContext
            if ($lineText -match '^\s*\[AUDIT SUGGESTION\]') { $insideWarningBlock = $false }
        }
        elseif ($lineText -match '^\s*\[AUDIT PASS\]' -or $lineText -match '(?i)\bpassed\b|\[PASS\]') {
            Write-BuildAuditLine -Text $lineText
        }
    }

    $status = Get-BuildAuditStatus -ExitCode $commandExitCode -AuditOnly
    $detail = if ($commandExitCode -eq 0) { '' } else { 'The check reported a potential issue.' }
    $result = New-BuildAuditResult -Name $Name -Status $status -ExitCode $commandExitCode -Detail $detail
    if ($status -eq 'Warning' -and -not $hasDetailedWarning) {
        # Provide one actionable but non-sensitive warning when a check has no public-facing diagnostic of its own.
        Write-BuildAuditLine -Text "[AUDIT WARNING] [$Name]: The check reported a potential issue. Review the relevant configuration and rerun the audit after adjustment." -WarningContext
    }
    return $result
}

Export-ModuleMember -Function Write-BuildAuditLine, Get-BuildAuditStatus, Test-OptionalPluginInstalled, New-BuildAuditResult, Invoke-BuildAuditCommand
