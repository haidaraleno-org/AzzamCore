# Use a dependency-free PowerShell smoke test for audit severity and optional-plugin detection.
$modulePath = Join-Path (Split-Path -Parent $PSScriptRoot) 'BuildAudit.psm1'
Import-Module -Name $modulePath -Force

function Assert-AuditTest {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) { throw 'Build-tool validation failed.' }
}

Assert-AuditTest ((Get-BuildAuditStatus -ExitCode 0 -AuditOnly) -eq 'Passed') 'successful audits should pass.'
Assert-AuditTest ((Get-BuildAuditStatus -ExitCode 1 -AuditOnly) -eq 'Warning') 'failed audits should be advisory warnings.'
Assert-AuditTest ((Get-BuildAuditStatus -ExitCode 1) -eq 'Failed') 'required build steps must remain distinguishable from audit warnings.'

# The shared writer colors only status tags; suggestion tags and message bodies remain neutral.
Assert-AuditTest ((Get-Command Write-BuildAuditLine -ErrorAction SilentlyContinue) -ne $null) 'the shared status writer must be available.'
$writerSource = Get-Content -LiteralPath $modulePath -Raw
Assert-AuditTest ($writerSource.Contains('remainingText') -and $writerSource.Contains('default { $null }')) 'message bodies and suggestion tags must not inherit status colors.'

$temporaryPlugins = Join-Path ([System.IO.Path]::GetTempPath()) ("azzamcore-audit-test-" + [guid]::NewGuid().ToString('N'))
$temporaryUnrelatedPlugins = $temporaryPlugins + '-unrelated'
try {
    # Both a missing directory and a directory without CommandWhitelist must be silent skip conditions.
    Assert-AuditTest (-not (Test-OptionalPluginInstalled -PluginDirectory $temporaryPlugins -PluginName 'CommandWhitelist')) 'a missing plugin directory must be skipped silently.'
    New-Item -ItemType Directory -Path $temporaryPlugins -Force | Out-Null
    New-Item -ItemType Directory -Path $temporaryUnrelatedPlugins -Force | Out-Null
    Assert-AuditTest (-not (Test-OptionalPluginInstalled -PluginDirectory $temporaryPlugins -PluginName 'CommandWhitelist')) 'an absent optional plugin must be skipped.'
    Set-Content -LiteralPath (Join-Path $temporaryUnrelatedPlugins 'NotCommandWhitelist.jar') -Value 'test' -NoNewline
    Assert-AuditTest (-not (Test-OptionalPluginInstalled -PluginDirectory $temporaryUnrelatedPlugins -PluginName 'CommandWhitelist')) 'a similarly named unrelated plugin must not activate the optional audit.'
    Set-Content -LiteralPath (Join-Path $temporaryPlugins 'CommandWhitelist-1.0.0.jar') -Value 'test' -NoNewline
    Assert-AuditTest (Test-OptionalPluginInstalled -PluginDirectory $temporaryPlugins -PluginName 'CommandWhitelist') 'an installed optional plugin JAR must be detected.'

    # Exercise the same command runner used by build.ps1; a failing advisory check must return Warning, not throw.
    if (Get-Command cmd.exe -ErrorAction SilentlyContinue) {
        $failingAuditCommand = Join-Path $temporaryPlugins 'audit-exit-17.cmd'
        # Write an ASCII batch file so cmd.exe receives no UTF-8 BOM before its first command.
        [System.IO.File]::WriteAllText($failingAuditCommand, "@echo off`r`nexit /b 17", [System.Text.Encoding]::ASCII)
        $auditResult = Invoke-BuildAuditCommand -Name 'Expected warning test' -Command $failingAuditCommand 6>$null
        Assert-AuditTest ($auditResult.Status -eq 'Warning' -and $auditResult.ExitCode -eq 17) 'non-zero audit commands must be returned as advisory warnings.'
    }
}
finally {
    if (Test-Path -LiteralPath $temporaryPlugins) { Remove-Item -LiteralPath $temporaryPlugins -Recurse -Force }
    if (Test-Path -LiteralPath $temporaryUnrelatedPlugins) { Remove-Item -LiteralPath $temporaryUnrelatedPlugins -Recurse -Force }
}

Write-BuildAuditLine -Text 'Build-tool checks passed.'
